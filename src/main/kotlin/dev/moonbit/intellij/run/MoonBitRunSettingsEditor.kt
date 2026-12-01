package dev.moonbit.intellij.run

import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.SettingsEditor
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.ui.components.JBTextField
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.dsl.listCellRenderer.textListCellRenderer
import com.intellij.util.execution.ParametersListUtil
import javax.swing.JComponent

/** The form in Run | Edit Configurations. */
class MoonBitRunSettingsEditor(private val project: Project) : SettingsEditor<MoonBitRunConfiguration>() {
    private val command = ComboBox(MoonCommand.entries.toTypedArray()).apply {
        renderer = textListCellRenderer("") { it.label }
    }
    private val target = ComboBox(MoonBitRunSpec.TARGETS.toTypedArray()).apply {
        renderer = textListCellRenderer("") { it.ifEmpty { "Module default" } }
    }
    private val workingDirectory = TextFieldWithBrowseButton()
    private val path = JBTextField()
    private val testNumber = JBTextField(6)
    private val arguments = JBTextField()
    private val programArguments = JBTextField()

    /** Kept while the number is unchanged, so editing other fields does not lose it. */
    private var loaded = MoonBitRunSpec()

    override fun createEditor(): JComponent {
        workingDirectory.addBrowseFolderListener(
            project, FileChooserDescriptorFactory.createSingleFolderDescriptor().withTitle("Working Directory"),
        )
        return panel {
            row("Command:") { cell(command) }
            row("Working directory:") { cell(workingDirectory).align(AlignX.FILL) }
            row("Package or file:") {
                cell(path).align(AlignX.FILL)
                    .comment("Relative to the working directory. Leave empty for the whole project.")
            }
            row("Test number:") {
                cell(testNumber).comment("Optional. The position of one test in the file, starting at 0.")
            }
            row("Target:") { cell(target) }
            row("moon options:") { cell(arguments).align(AlignX.FILL) }
            row("Program arguments:") {
                cell(programArguments).align(AlignX.FILL).comment("Used by the Run command.")
            }
        }
    }

    override fun resetEditorFrom(configuration: MoonBitRunConfiguration) {
        val spec = configuration.spec
        loaded = spec
        command.selectedItem = spec.command
        target.selectedItem = spec.target
        workingDirectory.text = configuration.workingDirectory
        path.text = spec.path
        testNumber.text = spec.testIndex?.toString().orEmpty()
        arguments.text = ParametersListUtil.join(spec.arguments)
        programArguments.text = ParametersListUtil.join(spec.programArguments)
    }

    override fun applyEditorTo(configuration: MoonBitRunConfiguration) {
        val index = testNumber.text.trim().toIntOrNull()?.takeIf { it >= 0 }
        val sameTest = index == loaded.testIndex && path.text.trim() == loaded.path
        configuration.workingDirectory = workingDirectory.text.trim()
        configuration.spec = MoonBitRunSpec(
            command = command.selectedItem as MoonCommand,
            path = path.text.trim(),
            testIndex = index,
            testName = if (sameTest) loaded.testName else "",
            target = target.selectedItem as String,
            arguments = ParametersListUtil.parse(arguments.text),
            programArguments = ParametersListUtil.parse(programArguments.text),
        )
    }
}
