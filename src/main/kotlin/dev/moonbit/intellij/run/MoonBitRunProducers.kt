package dev.moonbit.intellij.run

import com.intellij.execution.actions.ConfigurationContext
import com.intellij.execution.actions.LazyRunConfigurationProducer
import com.intellij.execution.configurations.ConfigurationFactory
import com.intellij.execution.lineMarker.ExecutorAction
import com.intellij.execution.lineMarker.RunLineMarkerContributor
import com.intellij.icons.AllIcons
import com.intellij.openapi.util.Ref
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDirectory
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.impl.source.tree.LeafPsiElement
import dev.moonbit.intellij.lang.DeclarationKind
import dev.moonbit.intellij.lang.MoonBitDeclaration
import dev.moonbit.intellij.lang.MoonBitFile
import dev.moonbit.intellij.lang.MoonBitFileType
import dev.moonbit.intellij.lsp.MoonBitProjectLayout
import dev.moonbit.intellij.lang.MoonBitTokenTypes as T

/** What running from a given place means: the command, and the directory to run it in. */
data class MoonBitRunTarget(val spec: MoonBitRunSpec, val workingDirectory: VirtualFile) {
    companion object {
        private val TEST_SUFFIXES = listOf("_test.mbt", "_wbtest.mbt")

        fun of(element: PsiElement): MoonBitRunTarget? = when {
            element is PsiDirectory -> directory(element.virtualFile)
            else -> (element.containingFile as? MoonBitFile)?.let { file ->
                // A whole file has no position inside it; its first leaf must not count as one.
                source(file, if (element is PsiFile) null else element.textRange.startOffset)
            }
        }

        private fun source(file: MoonBitFile, offset: Int?): MoonBitRunTarget? {
            if (file.fileType != MoonBitFileType) return null
            val virtualFile = file.originalFile.virtualFile ?: return null
            if (virtualFile.extension != "mbt" || !virtualFile.isInLocalFileSystem) return null
            val root = MoonBitProjectLayout.findRoot(virtualFile) ?: return null
            val path = VfsUtilCore.getRelativePath(virtualFile, root) ?: return null
            val packagePath = VfsUtilCore.getRelativePath(virtualFile.parent, root).orEmpty().ifEmpty { "." }

            val tests = MoonBitSourceEntries.testBlocks(file.viewProvider.contents)
            val main = MoonBitSourceEntries.mainFunction(file.viewProvider.contents)
            fun run() = MoonBitRunTarget(MoonBitRunSpec(MoonCommand.RUN, packagePath), root)
            fun test(block: TestBlock?) = MoonBitRunTarget(
                MoonBitRunSpec(MoonCommand.TEST, path, block?.index, block?.name.orEmpty()), root,
            )

            if (offset != null) {
                tests.firstOrNull { offset >= it.keywordOffset && offset < it.endOffset }?.let { return test(it) }
                if (main != null && offset in main) return run()
            }
            return when {
                main != null -> run()
                tests.isNotEmpty() || TEST_SUFFIXES.any(virtualFile.name::endsWith) -> test(null)
                else -> null
            }
        }

        /** A package directory runs its tests; a module or workspace root runs all of them. */
        private fun directory(directory: VirtualFile): MoonBitRunTarget? {
            if (!directory.isInLocalFileSystem) return null
            fun has(vararg names: String) = names.any { directory.findChild(it) != null }
            val isProjectRoot = has("moon.mod", "moon.mod.json", "moon.work", "moon.work.json")
            if (!isProjectRoot && !has("moon.pkg", "moon.pkg.json")) return null
            // findRoot looks above a file, so ask on behalf of something inside the directory.
            val child = directory.children.firstOrNull() ?: return null
            val root = MoonBitProjectLayout.findRoot(child) ?: return null
            val path = if (isProjectRoot && directory == root) "" else
                VfsUtilCore.getRelativePath(directory, root).orEmpty().ifEmpty { "." }
            return MoonBitRunTarget(MoonBitRunSpec(MoonCommand.TEST, path), root)
        }
    }
}

/** Offers a MoonBit configuration from the editor, the gutter and the project view. */
class MoonBitRunConfigurationProducer : LazyRunConfigurationProducer<MoonBitRunConfiguration>() {
    override fun getConfigurationFactory(): ConfigurationFactory =
        MoonBitRunConfigurationType.getInstance().configurationFactories.first()

    override fun setupConfigurationFromContext(
        configuration: MoonBitRunConfiguration,
        context: ConfigurationContext,
        sourceElement: Ref<PsiElement>,
    ): Boolean {
        val target = context.psiLocation?.let(MoonBitRunTarget::of) ?: return false
        configuration.spec = target.spec
        configuration.workingDirectory = target.workingDirectory.path
        configuration.setGeneratedName()
        return true
    }

    override fun isConfigurationFromContext(
        configuration: MoonBitRunConfiguration,
        context: ConfigurationContext,
    ): Boolean {
        val target = context.psiLocation?.let(MoonBitRunTarget::of) ?: return false
        val spec = configuration.spec
        // Options the user added by hand do not make it a different configuration.
        return configuration.workingDirectory == target.workingDirectory.path &&
            spec.copy(target = "", arguments = emptyList(), programArguments = emptyList()) == target.spec
    }
}

/** The gutter icons beside `fn main` and each `test` block. */
class MoonBitRunLineMarkerContributor : RunLineMarkerContributor() {
    override fun getInfo(element: PsiElement): Info? {
        if (element !is LeafPsiElement || element.elementType != T.KEYWORD) return null
        // The syntax tree answers this without reading the whole file for every keyword.
        val declaration = element.parent as? MoonBitDeclaration ?: return null
        val file = element.containingFile as? MoonBitFile ?: return null
        if (file.fileType != MoonBitFileType || file.virtualFile?.extension != "mbt") return null
        if (declaration.parent !== file) return null
        val starts = when {
            element.textMatches("test") -> declaration.kind == DeclarationKind.TEST
            element.textMatches("fn") -> declaration.kind == DeclarationKind.FUNCTION && declaration.name == "main"
            else -> false
        }
        if (!starts) return null
        return Info(AllIcons.RunConfigurations.TestState.Run, ExecutorAction.getActions(0), null)
    }
}
