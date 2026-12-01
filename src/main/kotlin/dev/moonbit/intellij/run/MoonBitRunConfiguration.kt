package dev.moonbit.intellij.run

import com.intellij.execution.Executor
import com.intellij.execution.configurations.ConfigurationType
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.LocatableConfigurationBase
import com.intellij.execution.configurations.LocatableRunConfigurationOptions
import com.intellij.execution.configurations.RunProfileState
import com.intellij.execution.configurations.RuntimeConfigurationError
import com.intellij.execution.configurations.SimpleConfigurationType
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.NotNullLazyValue
import com.intellij.util.execution.ParametersListUtil
import dev.moonbit.intellij.lang.MoonBitIcons
import dev.moonbit.intellij.settings.MoonBitSettings
import dev.moonbit.intellij.settings.MoonBitToolchain
import dev.moonbit.intellij.settings.MoonTool
import java.nio.file.Files
import java.nio.file.Path

class MoonBitRunConfigurationType : SimpleConfigurationType(
    ID, "MoonBit", "Run, test, build or check MoonBit code with moon",
    NotNullLazyValue.createValue { MoonBitIcons.FILE },
) {
    override fun createTemplateConfiguration(project: Project) = MoonBitRunConfiguration(project, this)

    override fun getOptionsClass() = MoonBitRunOptions::class.java

    companion object {
        const val ID = "MoonBitRunConfiguration"

        fun getInstance(): MoonBitRunConfigurationType =
            ConfigurationType.CONFIGURATION_TYPE_EP.findExtensionOrFail(MoonBitRunConfigurationType::class.java)
    }
}

/** What is saved with a run configuration. */
class MoonBitRunOptions : LocatableRunConfigurationOptions() {
    var command by string(MoonCommand.RUN.name)
    var workingDirectory by string("")
    var path by string("")
    /** -1 when no single test is selected. */
    var testIndex by property(-1)
    var testName by string("")
    var target by string("")
    var arguments by string("")
    var programArguments by string("")
}

class MoonBitRunConfiguration(project: Project, type: ConfigurationType) :
    LocatableConfigurationBase<MoonBitRunOptions>(project, type.configurationFactories.first(), null) {

    public override fun getOptions() = super.getOptions() as MoonBitRunOptions

    var workingDirectory: String
        get() = options.workingDirectory.orEmpty()
        set(value) {
            options.workingDirectory = value
        }

    var spec: MoonBitRunSpec
        get() = with(options) {
            MoonBitRunSpec(
                command = MoonCommand.entries.firstOrNull { it.name == command } ?: MoonCommand.RUN,
                path = path.orEmpty(),
                testIndex = testIndex.takeIf { it >= 0 },
                testName = testName.orEmpty(),
                target = target.orEmpty(),
                arguments = ParametersListUtil.parse(arguments.orEmpty()),
                programArguments = ParametersListUtil.parse(programArguments.orEmpty()),
            )
        }
        set(value) = with(options) {
            command = value.command.name
            path = value.path
            testIndex = value.testIndex ?: -1
            testName = value.testName
            target = value.target
            arguments = ParametersListUtil.join(value.arguments)
            programArguments = ParametersListUtil.join(value.programArguments)
        }

    override fun suggestedName(): String = spec.suggestedName()

    override fun getConfigurationEditor() = MoonBitRunSettingsEditor(project)

    override fun checkConfiguration() {
        if (MoonBitSettings.getInstance().toolchain().locate(MoonTool.MOON) == null) {
            throw RuntimeConfigurationError("The moon tool was not found. Check the MoonBit settings.")
        }
        if (workingDirectory.isBlank() || !Files.isDirectory(Path.of(workingDirectory))) {
            throw RuntimeConfigurationError("The working directory does not exist.")
        }
        if (spec.testIndex != null && (spec.command != MoonCommand.TEST || spec.path.isBlank())) {
            throw RuntimeConfigurationError("A test number needs the Test command and a file.")
        }
    }

    override fun getState(executor: Executor, environment: ExecutionEnvironment): RunProfileState =
        if (spec.command == MoonCommand.TEST) MoonBitTestState(this, environment)
        else MoonBitRunState(this, environment)

    companion object {
        fun commandLine(toolchain: MoonBitToolchain, moon: Path, directory: String, spec: MoonBitRunSpec) =
            GeneralCommandLine(moon.toString())
                .withParameters(spec.commandLineArguments())
                .withWorkingDirectory(Path.of(directory))
                .withEnvironment(toolchain.processEnvironment())
                .withCharset(Charsets.UTF_8)
    }
}
