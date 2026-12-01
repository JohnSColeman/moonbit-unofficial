package dev.moonbit.intellij.project

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.CapturingProcessHandler
import dev.moonbit.intellij.settings.MoonBitToolchain
import dev.moonbit.intellij.settings.MoonTool
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import kotlin.io.path.exists

class MoonBitProjectException(message: String) : Exception(message)

/**
 * Creates a project from the template built into `moon new`, so it always matches the installed
 * toolchain. `moon new` insists on an empty destination, which an IDE project directory may not be,
 * so it generates into a temporary directory and the result is copied across.
 */
object MoonBitProjectTemplate {
    private const val TIMEOUT_MILLIS = 60_000
    private val MODULE_NAME = Regex("[A-Za-z_][A-Za-z0-9_-]*")
    private val USER_NAME = Regex("[A-Za-z0-9_-]+")
    private val PROJECT_MARKERS = listOf("moon.work", "moon.mod", "moon.mod.json", "moon.pkg", "moon.pkg.json")

    fun moduleNameError(name: String): String? = when {
        MODULE_NAME.matches(name) -> null
        else -> "The module name must start with a letter or underscore, and contain only " +
            "ASCII letters, digits, dashes and underscores."
    }

    /** An empty user name is allowed: `moon` then uses the logged-in user, or a placeholder. */
    fun userNameError(user: String): String? = when {
        user.isEmpty() || USER_NAME.matches(user) -> null
        else -> "The user name can contain only ASCII letters, digits, dashes and underscores."
    }

    fun containsProject(directory: Path): Boolean = PROJECT_MARKERS.any { directory.resolve(it).exists() }

    fun command(
        moon: Path,
        toolchain: MoonBitToolchain,
        moduleName: String,
        userName: String,
        destination: Path,
    ): GeneralCommandLine {
        val command = GeneralCommandLine(moon.toString(), "new", "--name", moduleName)
        if (userName.isNotEmpty()) command.addParameters("--user", userName)
        command.addParameter(destination.toString())
        return command
            .withEnvironment(toolchain.processEnvironment())
            .withCharset(Charsets.UTF_8)
    }

    /** Adds a new MoonBit module to [directory] without overwriting anything already there. */
    @Throws(MoonBitProjectException::class)
    fun create(toolchain: MoonBitToolchain, directory: Path, moduleName: String, userName: String) {
        if (containsProject(directory)) {
            throw MoonBitProjectException("$directory already contains a MoonBit project, so nothing was added.")
        }
        val moon = toolchain.locate(MoonTool.MOON)
            ?: throw MoonBitProjectException("The moon tool was not found.")
        try {
            val temporary = Files.createTempDirectory("moonbit-new")
            try {
                val generated = temporary.resolve("module")
                val command = command(moon, toolchain, moduleName, userName, generated)
                    .withWorkingDirectory(temporary)
                val output = CapturingProcessHandler(command).runProcess(TIMEOUT_MILLIS)
                if (output.isTimeout) throw MoonBitProjectException("moon new did not finish in time.")
                if (output.exitCode != 0) {
                    throw MoonBitProjectException("moon new failed: ${output.stderr.trim()}")
                }
                copyInto(generated, directory)
            } finally {
                temporary.toFile().deleteRecursively()
            }
        } catch (e: IOException) {
            throw MoonBitProjectException("The project files could not be written: ${e.message}")
        } catch (e: ExecutionException) {
            throw MoonBitProjectException("moon could not be started: ${e.message}")
        }
    }

    /**
     * Copies the generated files, leaving existing ones alone. The repository that `moon new`
     * initialises is skipped, because the wizard has its own Git option. An existing `.gitignore`
     * gains the lines it lacks.
     */
    fun copyInto(generated: Path, directory: Path) {
        Files.walkFileTree(generated, object : SimpleFileVisitor<Path>() {
            private fun target(source: Path) = directory.resolve(generated.relativize(source))

            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (dir == generated.resolve(".git")) return FileVisitResult.SKIP_SUBTREE
                Files.createDirectories(target(dir))
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                val target = target(file)
                if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                    // COPY_ATTRIBUTES keeps the Git hook executable; NOFOLLOW_LINKS keeps links as links.
                    Files.copy(file, target, StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS)
                } else if (file == generated.resolve(".gitignore")) {
                    appendMissingLines(file, target)
                }
                return FileVisitResult.CONTINUE
            }
        })
    }

    private fun appendMissingLines(source: Path, target: Path) {
        val existing = Files.readString(target)
        val missing = Files.readAllLines(source) - existing.lines().toSet()
        if (missing.isEmpty()) return
        val separator = if (existing.isEmpty() || existing.endsWith("\n")) "" else "\n"
        Files.writeString(target, existing + separator + missing.joinToString("\n", postfix = "\n"))
    }
}
