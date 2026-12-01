package dev.moonbit.intellij

import com.intellij.execution.actions.ConfigurationContext
import com.intellij.execution.configurations.ConfigurationType
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.execution.process.CapturingProcessHandler
import com.intellij.execution.impl.RunManagerImpl
import com.intellij.execution.impl.RunnerAndConfigurationSettingsImpl
import com.intellij.execution.process.ProcessEvent
import com.intellij.execution.process.ProcessListener
import com.intellij.execution.runners.ExecutionEnvironmentBuilder
import com.intellij.execution.testframework.sm.runner.ui.SMTRunnerConsoleView
import com.intellij.openapi.application.runReadActionBlocking
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.HeavyPlatformTestCase
import com.intellij.testFramework.PlatformTestUtil
import dev.moonbit.intellij.run.MoonBitRunConfiguration
import dev.moonbit.intellij.run.MoonBitRunConfigurationProducer
import dev.moonbit.intellij.run.MoonBitRunConfigurationType
import dev.moonbit.intellij.run.MoonBitRunLineMarkerContributor
import dev.moonbit.intellij.run.MoonBitRunSpec
import dev.moonbit.intellij.run.MoonBitSourceHyperlink
import dev.moonbit.intellij.run.MoonBitSourceLinkFilter
import dev.moonbit.intellij.run.MoonCommand
import dev.moonbit.intellij.settings.MoonBitSettings
import dev.moonbit.intellij.settings.MoonTool
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

class MoonBitRunConfigurationTest : HeavyPlatformTestCase() {
    private lateinit var root: Path

    private val files = mapOf(
        "moon.mod" to "name = \"u/p\"\nversion = \"0.1.0\"\n",
        "moon.pkg" to "",
        "lib.mbt" to "///|\npub fn one() -> Int {\n  1\n}\n",
        "lib_test.mbt" to "///|\ntest \"good\" {\n  assert_eq(@p.one(), 1)\n}\n\n///|\ntest \"bad\" {\n  assert_eq(@p.one(), 2)\n}\n",
        "cmd/main/moon.pkg" to "pkgtype(kind: \"executable\")\n",
        "cmd/main/main.mbt" to "///|\nfn main {\n  println(\"hi\")\n}\n",
    )

    override fun setUp() {
        super.setUp()
        root = Files.createTempDirectory("moon-config-run").toRealPath()
        VfsRootAccess.allowRootAccess(testRootDisposable, root.toString())
        files.forEach { (name, text) -> root.resolve(name).apply { parent.createDirectories() }.writeText(text) }
        refresh("")
    }

    override fun tearDown() {
        try {
            root.toFile().deleteRecursively()
        } finally {
            super.tearDown()
        }
    }

    private fun refresh(name: String): VirtualFile {
        val file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(root.resolve(name))!!
        com.intellij.openapi.vfs.VfsUtil.markDirtyAndRefresh(false, true, true, file)
        return file
    }

    private fun psi(name: String) = PsiManager.getInstance(project).findFile(refresh(name))!!

    private fun leaf(name: String, text: String): PsiElement {
        val file = psi(name)
        return file.findElementAt(file.text.indexOf(text))!!
    }

    private fun produce(element: PsiElement): MoonBitRunConfiguration? {
        val context = ConfigurationContext(element)
        val producer = MoonBitRunConfigurationProducer()
        val settings = producer.createConfigurationFromContext(context) ?: return null
        val configuration = settings.configuration as MoonBitRunConfiguration
        assertTrue(producer.isConfigurationFromContext(configuration, context))
        assertEquals(root.toString(), configuration.workingDirectory)
        return configuration
    }

    fun testTheConfigurationDependsOnWhereItIsCreated() {
        assertNotNull(ConfigurationType.CONFIGURATION_TYPE_EP.findExtension(MoonBitRunConfigurationType::class.java))
        assertEquals(
            MoonBitRunSpec(MoonCommand.TEST, "lib_test.mbt", 1, "bad"),
            produce(leaf("lib_test.mbt", "@p.one(), 2"))!!.spec,
        )
        assertEquals(MoonBitRunSpec(MoonCommand.TEST, "lib_test.mbt"), produce(psi("lib_test.mbt"))!!.spec)
        assertEquals(MoonBitRunSpec(MoonCommand.RUN, "cmd/main"), produce(psi("cmd/main/main.mbt"))!!.spec)
        assertNull(produce(psi("lib.mbt")))

        val manager = PsiManager.getInstance(project)
        assertEquals(MoonBitRunSpec(MoonCommand.TEST), produce(manager.findDirectory(refresh(""))!!)!!.spec)
        assertEquals(
            MoonBitRunSpec(MoonCommand.TEST, "cmd/main"),
            produce(manager.findDirectory(refresh("cmd/main"))!!)!!.spec,
        )
    }

    fun testGutterIconsMarkTestsAndMain() {
        val contributor = MoonBitRunLineMarkerContributor()
        fun marked(name: String) = PsiTreeUtil.collectElements(psi(name)) { true }
            .filter { it.firstChild == null && contributor.getInfo(it) != null }
            .map { it.text to it.textRange.startOffset }
        assertEquals(listOf("test", "test"), marked("lib_test.mbt").map { it.first })
        assertEquals(listOf("fn"), marked("cmd/main/main.mbt").map { it.first })
        assertEmpty(marked("lib.mbt"))
    }

    fun testSavedConfigurationsKeepTheirSettings() {
        val manager = RunManagerImpl.getInstanceImpl(project)
        val factory = MoonBitRunConfigurationType.getInstance().configurationFactories.single()
        val original = manager.createConfiguration("x", factory) as RunnerAndConfigurationSettingsImpl
        val spec = MoonBitRunSpec(
            MoonCommand.TEST, "a_test.mbt", 0, "name with spaces", "js", listOf("--release", "a b"), listOf("c d"),
        )
        (original.configuration as MoonBitRunConfiguration).apply {
            this.spec = spec
            workingDirectory = "/somewhere"
        }
        val element = original.writeScheme()
        val restored = RunnerAndConfigurationSettingsImpl(manager)
        restored.readExternal(element, false)
        val configuration = restored.configuration as MoonBitRunConfiguration
        assertEquals(spec, configuration.spec)
        assertEquals("/somewhere", configuration.workingDirectory)

    }

    fun testRunningAMainPackagePrintsItsOutput() {
        if (MoonBitSettings.getInstance().toolchain().locate(MoonTool.MOON) == null) {
            println("SKIPPED: moon is not installed")
            return
        }
        val configuration = produce(psi("cmd/main/main.mbt"))!!
        val executor = DefaultRunExecutor.getRunExecutorInstance()
        val environment = ExecutionEnvironmentBuilder.create(executor, configuration).build()
        val result = configuration.getState(executor, environment).execute(executor, environment.runner)!!
        try {
            val handler = result.processHandler!!
            val output = StringBuffer()
            handler.addProcessListener(object : ProcessListener {
                override fun onTextAvailable(event: ProcessEvent, outputType: Key<*>) {
                    output.append(event.text)
                }
            })
            handler.startNotify()
            PlatformTestUtil.waitWithEventsDispatching(
                { "The program did not finish: $output" }, { handler.isProcessTerminated }, 120,
            )
            assertEquals(output.toString(), 0, handler.exitCode)
            assertTrue(output.toString(), output.lines().contains("hi"))
        } finally {
            com.intellij.openapi.util.Disposer.dispose(result.executionConsole!!)
        }
    }

    /** A workspace module that keeps its code in `src`, in a folder whose name has a space. */
    fun testShortPathsFromRealFailuresLinkToTheFailingLine() {
        val toolchain = MoonBitSettings.getInstance().toolchain()
        val moon = toolchain.locate(MoonTool.MOON)
        if (moon == null) {
            println("SKIPPED: moon is not installed")
            return
        }
        val source = "///|\ntest \"fails\" {\n  let _a = \"\uD83D\uDE00\uD83D\uDE00\" ; assert_eq(1, 2)\n}\n"
        val workspace = root.resolve("ws")
        mapOf(
            "moon.work" to "members = [\n  \"./m\",\n]\n",
            "m/moon.mod" to "name = \"u/m\"\nversion = \"0.1.0\"\nsource = \"src\"\n",
            "m/src/deep dir/moon.pkg" to "",
            "m/src/deep dir/a_test.mbt" to source,
        ).forEach { (name, text) -> workspace.resolve(name).apply { parent.createDirectories() }.writeText(text) }
        val command = MoonBitRunConfiguration.commandLine(
            toolchain, moon, workspace.toString(), MoonBitRunSpec(MoonCommand.TEST),
        )
        val output = CapturingProcessHandler(command).runProcess(120_000).stdout
        refresh("ws")

        val filter = MoonBitSourceLinkFilter(project, workspace)
        val line = output.lines().single { "FAILED" in it }
        val item = filter.applyFilter(line, line.length)!!.resultItems.single()
        val linked = line.substring(item.highlightStartOffset, item.highlightEndOffset)
        assertTrue(linked, linked.startsWith("src/deep dir/a_test.mbt:3:") && linked.endsWith("@u/m"))
        val descriptor = runReadActionBlocking {
            (item.hyperlinkInfo as MoonBitSourceHyperlink).descriptor(project)
        }
        assertEquals("a_test.mbt", descriptor.file.name)
        assertEquals(source.indexOf("assert_eq"), descriptor.offset)
    }

    fun testRunningTestsFillsTheResultsTree() {
        if (MoonBitSettings.getInstance().toolchain().locate(MoonTool.MOON) == null) {
            println("SKIPPED: moon is not installed")
            return
        }
        val configuration = produce(psi("lib_test.mbt"))!!
        val executor = DefaultRunExecutor.getRunExecutorInstance()
        val environment = ExecutionEnvironmentBuilder.create(executor, configuration).build()
        val result = configuration.getState(executor, environment).execute(executor, environment.runner)!!
        val console = result.executionConsole as SMTRunnerConsoleView
        try {
            val handler = result.processHandler!!
            handler.startNotify()
            val tree = console.resultsViewer.testsRootNode
            PlatformTestUtil.waitWithEventsDispatching(
                { "Tests did not finish: ${tree.allTests.map { it.name }}" },
                { handler.isProcessTerminated && !tree.isInProgress && tree.allTests.count { it.isLeaf } >= 2 },
                120,
            )
            val leaves = tree.allTests.filter { it.isLeaf }.associateBy { it.name }
            assertEquals(setOf("good", "bad"), leaves.keys)
            assertTrue(leaves.getValue("good").isPassed)
            assertTrue(leaves.getValue("bad").isDefect)

            val location = runReadActionBlocking {
                leaves.getValue("bad").getLocation(project, com.intellij.psi.search.GlobalSearchScope.allScope(project))
            }!!
            val element = location.psiElement
            assertEquals("lib_test.mbt", element.containingFile.name)
            assertEquals(files.getValue("lib_test.mbt").indexOf("test \"bad\""), element.textRange.startOffset)
        } finally {
            com.intellij.openapi.util.Disposer.dispose(console)
        }
    }
}
