package dev.moonbit.intellij.lsp

import com.intellij.openapi.vfs.VirtualFile

object MoonBitProjectLayout {
    /** Files marking the root of a workspace or module, which is what the language server analyses. */
    private val MODULE_MARKERS = listOf("moon.mod", "moon.mod.json")
    private val WORKSPACE_MARKERS = listOf("moon.work", "moon.work.json")
    private val PACKAGE_MARKERS = listOf("moon.pkg", "moon.pkg.json")

    private val SERVER_SUFFIXES = listOf(".mbt", ".mbtp", ".mbtx", ".mbt.md")

    fun isServerFile(fileName: String) = SERVER_SUFFIXES.any(fileName::endsWith)

    /**
     * The directory to start the language server in: the outermost workspace, else the nearest
     * module, else the outermost package. Null for a loose file.
     */
    fun findRoot(file: VirtualFile): VirtualFile? {
        val ancestors = generateSequence(file.parent) { it.parent }.toList()
        fun VirtualFile.hasAny(markers: List<String>) = markers.any { findChild(it) != null }
        return ancestors.lastOrNull { it.hasAny(WORKSPACE_MARKERS) }
            ?: ancestors.firstOrNull { it.hasAny(MODULE_MARKERS) }
            ?: ancestors.lastOrNull { it.hasAny(PACKAGE_MARKERS) }
    }
}
