package dev.moonbit.intellij.run

import com.intellij.execution.filters.Filter
import com.intellij.execution.filters.HyperlinkInfo
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import java.nio.file.InvalidPathException
import java.nio.file.Path

/**
 * Opens a file at a `moon` position. The IDE's own file link takes only a line and column, and
 * counts columns differently, so the offset is worked out here, when the link is followed.
 */
class MoonBitSourceHyperlink(private val file: VirtualFile, private val line: Int, private val column: Int) :
    HyperlinkInfo {
    override fun navigate(project: Project) {
        if (file.isValid) descriptor(project).navigate(true)
    }

    fun descriptor(project: Project): OpenFileDescriptor {
        val offset = FileDocumentManager.getInstance().getDocument(file)?.let {
            MoonBitSourceLinkFilter.offsetOf(it.charsSequence, line, column)
        }
        return if (offset != null) OpenFileDescriptor(project, file, offset)
        else OpenFileDescriptor(project, file, line - 1, column - 1)
    }
}

/**
 * Links the source positions that `moon` prints. Compiler diagnostics use an absolute path
 * (`/p/a.mbt:3:7`). Failed assertions use a path relative to a module, followed by its name
 * (`src/a.mbt:3:7-3:20@user/module`).
 */
class MoonBitSourceLinkFilter(private val project: Project, private val workingDirectory: Path) : Filter {
    private val modules by lazy { MoonBitModules.find(workingDirectory) }

    override fun applyFilter(line: String, entireLength: Int): Filter.Result? {
        val (position, file) = moduleLink(line)
            ?: findAbsolute(line)?.let { position ->
                LocalFileSystem.getInstance().findFileByPath(position.path)?.let { position to it }
            }
            ?: return null
        val lineStart = entireLength - line.length
        return Filter.Result(
            lineStart + position.range.first, lineStart + position.range.last + 1,
            MoonBitSourceHyperlink(file, position.line, position.column),
        )
    }

    private fun moduleLink(line: String): Pair<Position, VirtualFile>? {
        for (candidate in findRelative(line)) {
            val module = modules[candidate.module] ?: continue
            // moon writes these from the module directory; the source directory is a fallback.
            for (base in listOf(module.directory, module.source)) {
                val path = try {
                    base.resolve(candidate.position.path)
                } catch (_: InvalidPathException) {
                    continue
                }
                val file = LocalFileSystem.getInstance().findFileByNioFile(path) ?: continue
                return candidate.position to file
            }
        }
        return null
    }

    /** [line] and [column] start at 1. [range] is the part of the output line to underline. */
    data class Position(val path: String, val line: Int, val column: Int, val range: IntRange)

    data class RelativePosition(val module: String, val position: Position)

    companion object {
        private val ABSOLUTE =
            Regex("""((?:[A-Za-z]:)?[/\\][^:\n\[\]"']*\.(?:mbt|mbtp|mbtx|mbti|mbt\.md|pkg|mod)):(\d+):(\d+)""")
        private val RELATIVE_END =
            Regex("""\.(?:mbt|mbtp|mbtx|mbt\.md):(\d+):(\d+)-\d+:\d+@([^\s:"'()\[\]]+)""")

        fun findAbsolute(line: String): Position? = ABSOLUTE.find(line)?.let {
            Position(it.groupValues[1], it.groupValues[2].toInt(), it.groupValues[3].toInt(), it.range)
        }

        /**
         * The readings of a module-relative position, longest path first. A path may contain
         * spaces, so where it starts is only settled by which reading names a file that exists.
         */
        fun findRelative(line: String): List<RelativePosition> {
            val end = RELATIVE_END.find(line) ?: return emptyList()
            val (number, column, module) = end.destructured
            val pathEnd = line.indexOf(':', end.range.first)
            return (0 until end.range.first)
                .filter { (it == 0 || line[it - 1] == ' ') && line[it] != ' ' }
                .map { start ->
                    val path = line.substring(start, pathEnd)
                    RelativePosition(
                        module, Position(path, number.toInt(), column.toInt(), start..end.range.last),
                    )
                }
                .filterNot { it.position.path.startsWith("/") || it.position.path.startsWith("\\") }
        }

        /** The offset of a `moon` position. Its columns count characters, so an emoji is one. */
        fun offsetOf(text: CharSequence, line: Int, column: Int): Int? {
            var offset = 0
            repeat(line - 1) {
                val newline = text.indexOf('\n', offset)
                if (newline < 0) return null
                offset = newline + 1
            }
            var remaining = column - 1
            while (remaining > 0 && offset < text.length && text[offset] != '\n') {
                offset += Character.charCount(Character.codePointAt(text, offset))
                remaining--
            }
            return offset
        }
    }
}
