package dev.moonbit.intellij.lsp

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.platform.lsp.api.LspClient
import com.intellij.platform.lsp.api.LspClientDescriptor
import com.intellij.platform.lsp.api.LspClientManager
import com.intellij.platform.lsp.api.LspIntegrationProvider
import com.intellij.platform.lsp.api.customization.LspCustomization
import com.intellij.platform.lsp.api.customization.LspFormattingDisabled
import com.intellij.platform.lsp.api.customization.LspInlayHintDisabled
import com.intellij.platform.lsp.api.customization.LspInlayHintSupport
import com.intellij.platform.lsp.api.customization.LspSemanticTokensDisabled
import com.intellij.platform.lsp.api.customization.LspSemanticTokensSupport
import com.intellij.platform.lsp.api.lsWidget.LspClientWidgetItem
import dev.moonbit.intellij.highlight.MoonBitColors
import dev.moonbit.intellij.lang.MoonBitIcons
import dev.moonbit.intellij.settings.MoonBitConfigurable
import dev.moonbit.intellij.settings.MoonBitSettings
import dev.moonbit.intellij.settings.MoonTool

class MoonBitLspIntegrationProvider : LspIntegrationProvider {
    override fun fileOpened(project: Project, file: VirtualFile, clientStarter: LspIntegrationProvider.LspClientStarter) {
        if (!MoonBitProjectLayout.isServerFile(file.name) || !file.isInLocalFileSystem) return
        val settings = MoonBitSettings.getInstance()
        if (!settings.state.languageServerEnabled) return
        if (settings.toolchain().locate(MoonTool.MOON_LSP) == null) return // the editor banner explains
        val root = MoonBitProjectLayout.findRoot(file) ?: return
        clientStarter.ensureClientStarted(MoonBitLspClientDescriptor(project, root))
    }

    override fun createWidgetItem(lspClient: LspClient, currentFile: VirtualFile?) =
        LspClientWidgetItem(lspClient, currentFile, MoonBitIcons.FILE, MoonBitConfigurable::class.java)
}

fun restartMoonBitLanguageServers(project: Project) {
    LspClientManager.getInstance(project).stopAndRestartClientsIfNeeded(MoonBitLspIntegrationProvider::class.java)
}

/**
 * Connects the IDE to `moon-lsp`, which supplies compiler diagnostics for unsaved edits, quick
 * fixes, completion, hover, signature help, navigation and rename.
 */
private class MoonBitLspClientDescriptor(project: Project, private val root: VirtualFile) :
    LspClientDescriptor(project, "MoonBit", root) {

    override fun isSupportedFile(file: VirtualFile) =
        MoonBitProjectLayout.isServerFile(file.name) && VfsUtilCore.isAncestor(root, file, true)

    override fun createCommandLine(): GeneralCommandLine {
        val toolchain = MoonBitSettings.getInstance().toolchain()
        val server = toolchain.locate(MoonTool.MOON_LSP)
            ?: throw ExecutionException("moon-lsp was not found. Check Settings | Languages & Frameworks | MoonBit.")
        return GeneralCommandLine(server.toString(), "--stdio")
            .withWorkingDirectory(root.toNioPath())
            .withEnvironment(toolchain.processEnvironment())
            .withCharset(Charsets.UTF_8)
    }

    override fun getLanguageId(file: VirtualFile) = when (file.extension) {
        "mbtp" -> "mbtp"
        "mbtx" -> "mbtx"
        "md" -> "markdown"
        else -> "moonbit"
    }

    override val lspCustomization: LspCustomization = object : LspCustomization() {
        // Formatting goes through moonfmt, which has its own settings entry.
        override val formattingCustomizer = LspFormattingDisabled

        override val inlayHintCustomizer =
            if (MoonBitSettings.getInstance().state.inlayHints) LspInlayHintSupport()
            else LspInlayHintDisabled

        override val semanticTokensCustomizer =
            if (MoonBitSettings.getInstance().state.semanticHighlighting) MoonBitSemanticTokens()
            else LspSemanticTokensDisabled
    }
}

/** moon-lsp reports its own token types, which the platform's default mapping does not know. */
private class MoonBitSemanticTokens : LspSemanticTokensSupport() {
    override val tokenTypes: List<String> = super.tokenTypes + listOf("function_call", "function_decl")

    override fun getTextAttributesKey(tokenType: String, modifiers: List<String>): TextAttributesKey? =
        when (tokenType) {
            "function_call" -> MoonBitColors.FUNCTION_CALL
            "function_decl" -> MoonBitColors.FUNCTION_DECLARATION
            else -> super.getTextAttributesKey(tokenType, modifiers)
        }
}
