package dev.moonbit.intellij.config

/**
 * A problem to show in a configuration file. [start] and [end] are offsets into its text, or null
 * when the problem belongs to the file as a whole. [recognised] is false when the message could not
 * be tied to this file, so it is passed on as it is.
 */
data class ConfigProblem(val message: String, val start: Int?, val end: Int?, val recognised: Boolean = true)

/** The configuration file being checked. [text] is exactly what is on disk, apart from line endings. */
data class CheckedFile(
    val path: String,
    val text: String,
    val isModuleRoot: Boolean,
    /** Bytes `moon` sees per line break beyond the single `\n` in [text]: 1 for CRLF files. */
    val extraBytesPerLineBreak: Int = 0,
) {
    val name: String = path.substringAfterLast('/')
    val directory: String = path.substringBeforeLast('/')
}

/**
 * Reads the plain-text errors that `moon check` prints for moon.pkg and moon.mod. `moon` stops at
 * the first broken manifest, so there is at most one problem, and it may concern another file.
 * Pure text processing: the formats are pinned down by tests against the real tool.
 */
object MoonCheckOutput {
    private val NUMBERED = Regex("""^\s*(?:\d+|Error \d+):\s""")
    private val PACKAGE_MANIFEST =
        Regex("""Unable to read `(moon\.pkg(?:\.json)?)` for module .*? package '.*?' at path '(.*?)', error: (.*)""", RegexOption.DOT_MATCHES_ALL)
    private val MODULE_MANIFEST = Regex("""failed to load `(.*?)`""", RegexOption.IGNORE_CASE)
    private val MISSING_IMPORT = Regex("""Cannot find import '(.+?)' in ([^\s@]+)@""")
    private val IMPORT_LOOP = Regex("""Import loop detected: (.+)""")
    private val REGISTRY_DEPENDENCY = Regex("""Failed to resolve registry dependency `(.+?)`""")

    private val LINE_COLUMN = Regex("""\s*at line (\d+), column (\d+)""")
    private val BYTE_RANGE = Regex("""Lexing error at (\d+)\.\.(\d+)""")
    private val NAMED_KEY = listOf(
        Regex("""Unexpected key '(.+?)'"""),
        Regex("""invalid `(.+?)` in moon\."""),
        Regex("""`(.+?)` bad format"""),
    )

    /** The cause chain after `Caused by:`, outermost first, without its numbering. */
    private fun causes(output: String): List<String> {
        val lines = output.replace("\r\n", "\n").lines()
        val from = lines.indexOfFirst { it.trim() == "Caused by:" }
        if (from < 0) {
            val errors = lines.dropWhile { !it.startsWith("Error:") }
            val message = errors.joinToString("\n") { it.removePrefix("Error:").trim() }.trim()
            return listOfNotNull(message.ifEmpty { null })
        }
        return lines.drop(from + 1).filter { it.isNotBlank() }.map { it.replace(NUMBERED, "").trim() }
    }

    /** The problem [output] reports about [file], or null if it reports none or another file's. */
    fun problemFor(output: String, file: CheckedFile): ConfigProblem? {
        val causes = causes(output)
        if (causes.isEmpty()) return null
        val all = causes.joinToString("\n")

        PACKAGE_MANIFEST.find(all)?.let { match ->
            val (manifest, directory, detail) = match.destructured
            return if (file.name == manifest && samePath(directory, file.directory)) located(detail.trim(), file)
            else null
        }
        MODULE_MANIFEST.find(all)?.let { match ->
            if (!samePath(match.groupValues[1], file.path)) return null
            return located(all.substring(match.range.last + 1).trim().ifEmpty { all }, file)
        }
        MISSING_IMPORT.find(all)?.let { match ->
            val (import, packageName) = match.destructured
            val ownPackage = file.isModuleRoot ||
                packageName.substringAfterLast('/') == file.directory.substringAfterLast('/')
            if (file.name != "moon.pkg" || !ownPackage) return null
            return onLiteral("Cannot find import '$import'", import, file)
        }
        IMPORT_LOOP.find(all)?.let { match ->
            if (file.name != "moon.pkg") return null
            val loop = match.groupValues[1].split("->").map { it.trim() }
            val directoryName = file.directory.substringAfterLast('/')
            return loop.zipWithNext()
                .firstOrNull { (from, to) -> from.substringAfterLast('/') == directoryName && "\"$to\"" in file.text }
                ?.let { (_, to) -> onLiteral(match.value.trim(), to, file) }
        }
        REGISTRY_DEPENDENCY.find(all)?.let { match ->
            if (file.name != "moon.mod") return null
            return onLiteral(causes.last(), match.groupValues[1], file)
        }
        val aboutModule = "module dependency graph" in causes.first() || "in moon.mod" in all
        if (aboutModule) {
            if (file.name != "moon.mod") return null
            val detail = causes.filterNot { "module dependency graph" in it }.joinToString(": ")
            return located(detail.ifEmpty { all }, file)
        }
        if ("in moon.pkg" in all) return null

        return ConfigProblem(all, null, null, recognised = false)
    }

    private fun samePath(first: String, second: String) =
        first.replace('\\', '/').trimEnd('/') == second.trimEnd('/')

    /** Places [detail] using whichever position or key name it carries. */
    private fun located(detail: String, file: CheckedFile): ConfigProblem {
        LINE_COLUMN.find(detail)?.let { match ->
            val (line, column) = match.destructured
            val offset = offsetOfLineColumn(file.text, line.toInt(), column.toInt())
            val message = detail.removeRange(match.range)
            return if (offset == null) ConfigProblem(message, null, null) else around(message, file.text, offset)
        }
        BYTE_RANGE.find(detail)?.let { match ->
            val start = indexOfByte(file, match.groupValues[1].toInt())
            val end = indexOfByte(file, match.groupValues[2].toInt())
            return if (start != null && end != null && start < end) ConfigProblem("Lexing error", start, end)
            else if (start != null) around("Lexing error", file.text, start)
            else ConfigProblem(detail, null, null)
        }
        NAMED_KEY.firstNotNullOfOrNull { it.find(detail) }?.let { match ->
            val key = Regex("""(?m)^[ \t]*(${Regex.escape(match.groupValues[1])})\b""").find(file.text)?.groups?.get(1)
            if (key != null) return ConfigProblem(detail, key.range.first, key.range.last + 1)
        }
        return ConfigProblem(detail, null, null)
    }

    private fun onLiteral(message: String, value: String, file: CheckedFile): ConfigProblem? {
        // Module dependencies are written "name@version".
        val match = Regex(""""${Regex.escape(value)}(@[^"\n]*)?"""").find(file.text) ?: return null
        return ConfigProblem(message, match.range.first, match.range.last + 1)
    }

    /** Underlines the token at [offset]; at the end of a line or file, the last visible character. */
    private fun around(message: String, text: String, offset: Int): ConfigProblem {
        if (offset >= text.length || text[offset].isWhitespace()) {
            val previous = (minOf(offset, text.length) - 1 downTo 0).firstOrNull { !text[it].isWhitespace() }
                ?: return ConfigProblem(message, null, null)
            return ConfigProblem(message, previous, previous + 1)
        }
        var end = offset + 1
        if (text[offset] == '"') {
            while (end < text.length && text[end] != '\n' && text[end - 1].let { it != '"' || end == offset + 1 }) end++
        } else if (text[offset].isLetterOrDigit()) {
            while (end < text.length && text[end].isLetterOrDigit()) end++
        }
        return ConfigProblem(message, offset, end)
    }

    /** `moon` numbers lines and columns from 1 and counts columns in UTF-8 bytes. */
    private fun offsetOfLineColumn(text: String, line: Int, column: Int): Int? {
        var start = 0
        repeat(line - 1) {
            val next = text.indexOf('\n', start)
            if (next < 0) return text.length
            start = next + 1
        }
        return advanceBytes(text, start, column - 1, 0)
    }

    private fun indexOfByte(file: CheckedFile, byteOffset: Int) =
        advanceBytes(file.text, 0, byteOffset, file.extraBytesPerLineBreak)

    private fun advanceBytes(text: String, from: Int, bytes: Int, extraPerLineBreak: Int): Int? {
        if (bytes < 0) return null
        var index = from
        var remaining = bytes
        while (remaining > 0 && index < text.length) {
            val codePoint = text.codePointAt(index)
            remaining -= when {
                codePoint == '\n'.code -> 1 + extraPerLineBreak
                codePoint < 0x80 -> 1
                codePoint < 0x800 -> 2
                codePoint < 0x10000 -> 3
                else -> 4
            }
            index += Character.charCount(codePoint)
        }
        return index
    }
}
