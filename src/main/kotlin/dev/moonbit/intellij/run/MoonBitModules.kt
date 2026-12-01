package dev.moonbit.intellij.run

import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** Finds the files that `moon` names relative to a module, as in `[user/module] test pkg/a.mbt:3`. */
object MoonBitModules {
    private const val MAX_DEPTH = 8
    private val SKIPPED = setOf("_build", "target", "node_modules")
    private val DSL_NAME = Regex("""(?m)^\s*name\s*=\s*"([^"]+)"""")
    private val DSL_SOURCE = Regex("""(?m)^\s*(?:options\s*\(\s*)?source\s*[=:]\s*"([^"]*)"""")
    private val JSON_NAME = Regex(""""name"\s*:\s*"([^"]+)"""")
    private val JSON_SOURCE = Regex(""""source"\s*:\s*"([^"]*)"""")

    /** [directory] holds the manifest. [source] is where the packages are, often the same place. */
    data class Module(val directory: Path, val source: Path)

    /** Every module at or below [root], by name. */
    fun find(root: Path): Map<String, Module> {
        val result = LinkedHashMap<String, Module>()
        try {
            Files.walkFileTree(root, emptySet(), MAX_DEPTH, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    val name = dir.fileName?.toString().orEmpty()
                    if (dir != root && (name.startsWith(".") || name in SKIPPED)) return FileVisitResult.SKIP_SUBTREE
                    module(dir)?.let { (name, module) -> result.putIfAbsent(name, module) }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException) = FileVisitResult.CONTINUE
            })
        } catch (_: IOException) {
            // Links are a convenience, so an unreadable tree just means fewer of them.
        }
        return result
    }

    private fun module(directory: Path): Pair<String, Module>? {
        val dsl = directory.resolve("moon.mod")
        val json = directory.resolve("moon.mod.json")
        val (file, namePattern, sourcePattern) = when {
            Files.isRegularFile(dsl) -> Triple(dsl, DSL_NAME, DSL_SOURCE)
            Files.isRegularFile(json) -> Triple(json, JSON_NAME, JSON_SOURCE)
            else -> return null
        }
        val text = try {
            Files.readString(file)
        } catch (_: IOException) {
            return null
        }
        val name = namePattern.find(text)?.groupValues?.get(1) ?: return null
        val source = sourcePattern.find(text)?.groupValues?.get(1).orEmpty()
        return name to Module(directory, directory.resolve(source).normalize())
    }
}
