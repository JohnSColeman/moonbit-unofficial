package dev.moonbit.intellij.editor

import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.EditorNotificationPanel
import com.intellij.ui.EditorNotificationProvider
import dev.moonbit.intellij.lsp.MoonBitProjectLayout
import dev.moonbit.intellij.settings.MoonBitConfigurable
import dev.moonbit.intellij.settings.MoonBitSettings
import dev.moonbit.intellij.settings.MoonTool
import java.util.function.Function
import javax.swing.JComponent

/** Says why compiler errors and completion are missing, instead of failing silently. */
class MoonBitToolchainBanner : EditorNotificationProvider, DumbAware {
    override fun collectNotificationData(project: Project, file: VirtualFile): Function<in FileEditor, out JComponent?>? {
        if (!MoonBitProjectLayout.isServerFile(file.name) || file.name.endsWith(".md")) return null
        val settings = MoonBitSettings.getInstance()
        if (!settings.state.languageServerEnabled) return null
        val message = when {
            settings.toolchain().locate(MoonTool.MOON_LSP) == null ->
                "MoonBit language server (moon-lsp) not found. Only basic syntax checks are active."
            MoonBitProjectLayout.findRoot(file) == null ->
                "No moon.mod or moon.pkg above this file. Only basic syntax checks are active."
            else -> return null
        }
        return Function { editor ->
            EditorNotificationPanel(editor, EditorNotificationPanel.Status.Warning).apply {
                text = message
                createActionLabel("Configure MoonBit") {
                    ShowSettingsUtil.getInstance().showSettingsDialog(project, MoonBitConfigurable::class.java)
                }
            }
        }
    }
}
