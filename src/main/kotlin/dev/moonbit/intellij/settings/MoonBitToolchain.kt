package dev.moonbit.intellij.settings

import com.intellij.openapi.util.SystemInfo
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

enum class MoonTool(val executableName: String, val label: String) {
    MOON("moon", "Build tool (moon)"),
    MOONC("moonc", "Compiler (moonc)"),
    MOON_LSP("moon-lsp", "Language server (moon-lsp)"),
    MOONFMT("moonfmt", "Formatter (moonfmt)"),
}

/**
 * Where the MoonBit tools live, resolved from user settings and the environment. Immutable and free
 * of IDE state, so resolution is easy to test.
 */
data class MoonBitToolchain(
    val configuredHome: String,
    val overrides: Map<MoonTool, String>,
    val environment: Map<String, String>,
    val userHome: String,
    val windows: Boolean = SystemInfo.isWindows,
) {
    /** The toolchain directory: the setting, else `MOON_HOME`, else `~/.moon`. */
    val home: Path
        get() = Path.of(
            configuredHome.ifBlank { null }
                ?: environment["MOON_HOME"]?.ifBlank { null }
                ?: "$userHome${File.separator}.moon"
        )

    private fun fileName(tool: MoonTool) = if (windows) "${tool.executableName}.exe" else tool.executableName

    /** An explicit override is used as written, so a mistyped path is reported rather than ignored. */
    fun locate(tool: MoonTool): Path? {
        val override = overrides[tool].orEmpty().trim()
        if (override.isNotEmpty()) return Path.of(override).takeIf(::isRunnable)

        val bundled = home.resolve("bin").resolve(fileName(tool))
        if (isRunnable(bundled)) return bundled

        // A configured toolchain directory is authoritative; only auto-detection searches PATH.
        if (configuredHome.isNotBlank()) return null
        return environment["PATH"].orEmpty()
            .split(File.pathSeparator)
            .filter { it.isNotBlank() }
            .map { Path.of(it, fileName(tool)) }
            .firstOrNull(::isRunnable)
    }

    /**
     * Why the configured paths cannot be saved, or null if they can. Only values the user typed are
     * judged: leaving everything empty is always acceptable, even with no toolchain installed.
     */
    fun configurationError(): String? {
        if (configuredHome.isNotBlank() && !Files.isDirectory(Path.of(configuredHome.trim()))) {
            return "The MoonBit toolchain directory does not exist: ${configuredHome.trim()}"
        }
        return MoonTool.entries
            .filter { !overrides[it].isNullOrBlank() && locate(it) == null }
            .map { "The ${it.executableName} path is not an executable file: ${overrides.getValue(it).trim()}" }
            .firstOrNull()
    }

    private fun isRunnable(path: Path) = Files.isRegularFile(path) && Files.isExecutable(path)

    /**
     * Environment for MoonBit processes. An IDE started from the desktop often lacks the shell's
     * PATH, and moon-lsp has to find its sibling tools.
     */
    fun processEnvironment(): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val toolDirectories = MoonTool.entries.mapNotNull { locate(it)?.parent?.toString() }
        val path = (toolDirectories + environment["PATH"].orEmpty())
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(File.pathSeparator)
        result["PATH"] = path
        if (configuredHome.isNotBlank()) result["MOON_HOME"] = configuredHome
        // Variables understood by `moon` for replacing individual tools.
        mapOf(
            MoonTool.MOON to "MOON_OVERRIDE",
            MoonTool.MOONC to "MOONC_OVERRIDE",
            MoonTool.MOONFMT to "MOONFMT_OVERRIDE",
        ).forEach { (tool, variable) ->
            if (!overrides[tool].isNullOrBlank()) locate(tool)?.let { result[variable] = it.toString() }
        }
        return result
    }
}
