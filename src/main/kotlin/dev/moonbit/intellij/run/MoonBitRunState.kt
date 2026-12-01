package dev.moonbit.intellij.run

import com.intellij.execution.DefaultExecutionResult
import com.intellij.execution.ExecutionException
import com.intellij.execution.ExecutionResult
import com.intellij.execution.Executor
import com.intellij.execution.configurations.CommandLineState
import com.intellij.execution.process.KillableColoredProcessHandler
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.process.ProcessTerminatedListener
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.execution.runners.ProgramRunner
import com.intellij.execution.testframework.sm.SMTestRunnerConnectionUtil
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import dev.moonbit.intellij.settings.MoonBitSettings
import dev.moonbit.intellij.settings.MoonTool
import java.nio.file.Path

/** Runs `moon` with its output in a console, with links on source positions. */
open class MoonBitRunState(
    protected val configuration: MoonBitRunConfiguration,
    environment: ExecutionEnvironment,
) : CommandLineState(environment) {
    init {
        addConsoleFilters(linkFilter())
    }

    protected fun linkFilter() =
        MoonBitSourceLinkFilter(configuration.project, Path.of(configuration.workingDirectory))

    override fun startProcess(): ProcessHandler {
        val toolchain = MoonBitSettings.getInstance().toolchain()
        val moon = toolchain.locate(MoonTool.MOON)
            ?: throw ExecutionException("The moon tool was not found. Check Settings | Languages & Frameworks | MoonBit.")
        // moon reads from disk, so unsaved edits would otherwise be left out.
        FileDocumentManager.getInstance().saveAllDocuments()
        val directory = configuration.workingDirectory
        val handler = KillableColoredProcessHandler(
            MoonBitRunConfiguration.commandLine(toolchain, moon, directory, resolve(configuration.spec, directory)),
        )
        ProcessTerminatedListener.attach(handler)
        return handler
    }

    /** Brings a single test's number up to date with its file. */
    private fun resolve(spec: MoonBitRunSpec, directory: String): MoonBitRunSpec {
        if (spec.testIndex == null || spec.testName.isEmpty()) return spec
        val path = Path.of(directory).resolve(spec.path)
        val file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path)
            ?: throw ExecutionException("The test file does not exist: $path")
        val text = FileDocumentManager.getInstance().getCachedDocument(file)?.charsSequence ?: VfsUtil.loadText(file)
        val index = spec.currentTestIndex(MoonBitSourceEntries.testBlocks(text))
            ?: throw ExecutionException("The test \"${spec.testName}\" is no longer in ${spec.path}.")
        return spec.copy(testIndex = index)
    }
}

/** Runs `moon test` and shows its results as a tree. */
class MoonBitTestState(configuration: MoonBitRunConfiguration, environment: ExecutionEnvironment) :
    MoonBitRunState(configuration, environment) {

    override fun execute(executor: Executor, runner: ProgramRunner<*>): ExecutionResult {
        val handler = startProcess()
        val properties = MoonBitTestConsoleProperties(configuration, executor)
        val console = SMTestRunnerConnectionUtil.createAndAttachConsole(
            MoonBitTestConsoleProperties.FRAMEWORK, handler, properties,
        )
        console.addMessageFilter(linkFilter())
        return DefaultExecutionResult(console, handler)
    }
}
