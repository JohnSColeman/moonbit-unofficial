package dev.moonbit.intellij.run

import com.intellij.execution.Executor
import com.intellij.execution.Location
import com.intellij.execution.PsiLocation
import com.intellij.execution.testframework.TestConsoleProperties
import com.intellij.execution.testframework.sm.SMCustomMessagesParsing
import com.intellij.execution.testframework.sm.runner.OutputToGeneralTestEventsConverter
import com.intellij.execution.testframework.sm.runner.SMTRunnerConsoleProperties
import com.intellij.execution.testframework.sm.runner.SMTestLocator
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiManager
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.execution.process.ProcessOutputType
import com.intellij.execution.testframework.sm.ServiceMessageBuilder
import java.nio.file.Path

class MoonBitTestConsoleProperties(
    private val moonConfiguration: MoonBitRunConfiguration,
    executor: Executor,
) : SMTRunnerConsoleProperties(moonConfiguration, FRAMEWORK, executor), SMCustomMessagesParsing {
    init {
        // Passing tests are shown too: with a handful of tests an empty tree looks broken.
        setIfUndefined(HIDE_PASSED_TESTS, false)
    }

    override fun createTestEventsConverter(
        testFrameworkName: String,
        consoleProperties: TestConsoleProperties,
    ): OutputToGeneralTestEventsConverter = MoonBitTestEventsConverter(testFrameworkName, consoleProperties)

    override fun getTestLocator(): SMTestLocator =
        MoonBitTestLocator(Path.of(moonConfiguration.workingDirectory))

    companion object {
        const val FRAMEWORK = "MoonBit"
    }
}

/** Turns `moon test -v` output into the messages the test runner understands. */
class MoonBitTestEventsConverter(framework: String, properties: TestConsoleProperties) :
    OutputToGeneralTestEventsConverter(framework, properties) {
    private val parser = MoonTestOutputParser()
    private val messages = MoonBitTestMessages()

    override fun processConsistentText(text: String, outputType: Key<*>) {
        // Only standard output carries results; compiler messages arrive on standard error.
        if (!ProcessOutputType.isStdout(outputType)) {
            super.processConsistentText(text, outputType)
            return
        }
        send(messages.translate(parser.line(text.trimEnd('\n', '\r'))), outputType)
    }

    override fun flushBufferOnProcessTermination(exitCode: Int) {
        super.flushBufferOnProcessTermination(exitCode)
        send(messages.translate(parser.end()) + messages.close(), ProcessOutputType.STDOUT)
    }

    private fun send(lines: List<String>, outputType: Key<*>) =
        lines.forEach { super.processConsistentText(it + "\n", outputType) }
}

/** Groups results into one suite per file. Lines that are not messages are shown as output. */
class MoonBitTestMessages {
    private var suite: String? = null

    fun translate(events: List<MoonTestEvent>): List<String> = events.flatMap { event ->
        when (event) {
            is MoonTestEvent.Output -> listOf(event.text)
            is MoonTestEvent.Finished -> close() + event.text
            is MoonTestEvent.Result -> result(event)
        }
    }

    fun close(): List<String> {
        val open = suite ?: return emptyList()
        suite = null
        return listOf(ServiceMessageBuilder.testSuiteFinished(open).toString())
    }

    private fun result(result: MoonTestEvent.Result): List<String> = buildList {
        val file = "${result.module}: ${result.file}"
        if (suite != file) {
            addAll(close())
            suite = file
            add(
                ServiceMessageBuilder.testSuiteStarted(file)
                    .addAttribute("locationHint", MoonBitTestLocator.url(result.module, result.file, 1))
                    .toString(),
            )
        }
        add(
            ServiceMessageBuilder.testStarted(result.name)
                .addAttribute("locationHint", MoonBitTestLocator.url(result.module, result.file, result.line))
                .toString(),
        )
        result.failure?.let {
            add(
                ServiceMessageBuilder.testFailed(result.name)
                    .addAttribute("message", it.ifEmpty { "Test failed" })
                    .toString(),
            )
        }
        add(ServiceMessageBuilder.testFinished(result.name).toString())
    }
}

/** Takes a double-click in the results tree to the test's source line. */
class MoonBitTestLocator(private val root: Path) : SMTestLocator {
    private val modules by lazy { MoonBitModules.find(root) }

    override fun getLocation(
        protocol: String,
        path: String,
        project: Project,
        scope: GlobalSearchScope,
    ): List<Location<*>> {
        if (protocol != PROTOCOL) return emptyList()
        val (module, file, line) = path.split('|').takeIf { it.size == 3 } ?: return emptyList()
        val source = modules[module]?.source?.resolve(file) ?: return emptyList()
        val virtualFile = LocalFileSystem.getInstance().findFileByNioFile(source) ?: return emptyList()
        val psiFile = PsiManager.getInstance(project).findFile(virtualFile) ?: return emptyList()
        val document = PsiDocumentManager.getInstance(project).getDocument(psiFile) ?: return emptyList()
        val number = (line.toIntOrNull() ?: 1).minus(1).coerceIn(0, maxOf(0, document.lineCount - 1))
        // The first visible character, so that the element found is on the line itself.
        var offset = document.getLineStartOffset(number)
        while (offset < document.textLength && document.charsSequence[offset] == ' ') offset++
        return listOf(PsiLocation(psiFile.findElementAt(offset) ?: psiFile))
    }

    companion object {
        const val PROTOCOL = "moonbit"

        fun url(module: String, file: String, line: Int) = "$PROTOCOL://$module|$file|$line"
    }
}
