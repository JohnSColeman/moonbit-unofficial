package dev.moonbit.intellij.settings

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.util.ExecUtil
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.BoundSearchableConfigurable
import com.intellij.openapi.options.ConfigurationException
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.ui.DialogPanel
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.ui.EditorNotifications
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.bindSelected
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.panel
import dev.moonbit.intellij.lsp.restartMoonBitLanguageServers
import java.nio.file.Path

/** Settings | Languages & Frameworks | MoonBit */
class MoonBitConfigurable : BoundSearchableConfigurable("MoonBit", ID, ID) {
    private val settings = MoonBitSettings.getInstance()

    /** The toolchain as currently typed into the panel, which may not have been applied. */
    private var typedToolchain: (() -> MoonBitToolchain)? = null

    override fun createPanel(): DialogPanel {
        val options = settings.state
        lateinit var home: TextFieldWithBrowseButton
        val toolFields = LinkedHashMap<MoonTool, TextFieldWithBrowseButton>()
        val report = JBTextArea(6, 60).apply {
            isEditable = false
            lineWrap = true
            wrapStyleWord = true
        }

        /** The toolchain described by what is currently typed, which may not be applied yet. */
        fun draft() = settings.toolchain(
            options.copy(
                toolchainHome = home.text,
                moonPath = toolFields.getValue(MoonTool.MOON).text,
                mooncPath = toolFields.getValue(MoonTool.MOONC).text,
                lspPath = toolFields.getValue(MoonTool.MOON_LSP).text,
                moonfmtPath = toolFields.getValue(MoonTool.MOONFMT).text,
            )
        )

        typedToolchain = ::draft

        return panel {
            group("Toolchain") {
                row("Toolchain directory:") {
                    home = textFieldWithBrowseButton(
                        FileChooserDescriptorFactory.createSingleFolderDescriptor()
                            .withTitle("MoonBit Toolchain Directory")
                            .withShowHiddenFiles(true)
                    ).bindText(options::toolchainHome)
                        .align(AlignX.FILL)
                        .comment("Leave empty to use MOON_HOME, ~/.moon or the tools on PATH.")
                        .component
                }
                val bindings = mapOf(
                    MoonTool.MOON to options::moonPath,
                    MoonTool.MOONC to options::mooncPath,
                    MoonTool.MOON_LSP to options::lspPath,
                    MoonTool.MOONFMT to options::moonfmtPath,
                )
                bindings.forEach { (tool, property) ->
                    row("${tool.label}:") {
                        toolFields[tool] = textFieldWithBrowseButton(
                            FileChooserDescriptorFactory.createSingleFileNoJarsDescriptor()
                                .withTitle(tool.label)
                                .withShowHiddenFiles(true)
                        ).bindText(property)
                            .align(AlignX.FILL)
                            .component
                    }
                }
                row {
                    comment("Leave a path empty to use the tool from the toolchain directory.")
                }
                row {
                    button("Check Toolchain") {
                        val toolchain = draft()
                        report.text = ProgressManager.getInstance().runProcessWithProgressSynchronously<String, RuntimeException>(
                            { describe(toolchain) }, "Checking MoonBit Toolchain", true, null,
                        )
                    }
                }
                row { scrollCell(report).align(AlignX.FILL) }
            }
            group("Configuration Files") {
                row {
                    checkBox("Check moon.pkg and moon.mod with moon check")
                        .bindSelected(options::configCheckEnabled)
                        .comment("Runs a dry run in trusted projects when the file is saved. Nothing is compiled.")
                }
            }
            group("Language Server") {
                row {
                    checkBox("Use the MoonBit language server")
                        .bindSelected(options::languageServerEnabled)
                        .comment("Type errors, warnings, quick fixes, completion, hover, navigation and rename.")
                }
                row { checkBox("Semantic highlighting").bindSelected(options::semanticHighlighting) }
                row { checkBox("Inlay hints from the language server").bindSelected(options::inlayHints) }
            }
        }
    }

    private fun describe(toolchain: MoonBitToolchain): String = buildString {
        appendLine("Toolchain directory: ${toolchain.home}")
        MoonTool.entries.forEach { tool ->
            val path = toolchain.locate(tool)
            appendLine("${tool.executableName}: ${if (path == null) "not found" else "$path ${version(tool, path, toolchain)}"}")
        }
    }

    private fun version(tool: MoonTool, path: Path, toolchain: MoonBitToolchain): String {
        val argument = when (tool) {
            MoonTool.MOON -> "version"
            MoonTool.MOONC -> "-v"
            MoonTool.MOON_LSP -> "--version"
            MoonTool.MOONFMT -> return ""
        }
        return try {
            val command = GeneralCommandLine(path.toString(), argument)
                .withEnvironment(toolchain.processEnvironment())
            val output = ExecUtil.execAndGetOutput(command, 10_000)
            val line = (output.stdout + output.stderr).lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
            "($line)"
        } catch (e: com.intellij.execution.ExecutionException) {
            "(failed to run: ${e.message})"
        }
    }

    override fun apply() {
        // Validate what is typed before super.apply() copies it into the saved settings.
        typedToolchain?.invoke()?.configurationError()?.let { throw ConfigurationException(it) }
        super.apply()
        ApplicationManager.getApplication().invokeLater({
            ProjectManager.getInstance().openProjects.filterNot { it.isDisposed }.forEach {
                restartMoonBitLanguageServers(it)
                EditorNotifications.getInstance(it).updateAllNotifications()
                DaemonCodeAnalyzer.getInstance(it).restart("MoonBit settings changed")
            }
        }, ModalityState.nonModal())
    }

    companion object {
        const val ID = "com.qbyteconsulting.moonbit.settings"
    }
}
