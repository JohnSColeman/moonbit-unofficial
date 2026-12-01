package dev.moonbit.intellij

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.CapturingProcessHandler
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import dev.moonbit.intellij.run.MoonBitModules
import dev.moonbit.intellij.run.MoonBitRunSpec
import dev.moonbit.intellij.run.MoonBitSourceEntries
import dev.moonbit.intellij.run.MoonBitSourceLinkFilter
import dev.moonbit.intellij.run.MoonCommand
import dev.moonbit.intellij.run.MoonTestEvent
import dev.moonbit.intellij.run.MoonTestOutputParser
import dev.moonbit.intellij.settings.MoonBitToolchain
import dev.moonbit.intellij.settings.MoonTool
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** Those that read moon's output run the installed `moon`, so they catch changes to its format. */
class MoonBitRunLogicTest : BasePlatformTestCase() {
    private val toolchain = MoonBitToolchain("", emptyMap(), System.getenv(), System.getProperty("user.home"))

    /** A workspace of two modules, one of which keeps its sources in `src`. */
    private val workspace = mapOf(
        "moon.work" to "members = [\n  \"./one\",\n  \"./two\",\n]\n",
        "one/moon.mod" to "name = \"u/one\"\nversion = \"0.1.0\"\n",
        "one/moon.pkg" to "",
        "one/a_test.mbt" to """
            ///|
            #skip
            test "skipped" {
            }

            ///|
            test "passes" {
              println("printed by a test")
            }

            ///|
            fn helper() -> String {
              "test \"not a test\" { }"
            }

            // test "also not a test" {
            ///|
            test {
              ignore(helper())
              fail("first line\nsecond line")
            }

            ///|
            test "has \"quotes\" and é" {
            }
        """.trimIndent() + "\n",
        "two/moon.mod" to "name = \"u/two\"\nversion = \"0.1.0\"\nsource = \"src\"\n",
        "two/src/pkg/moon.pkg" to "",
        "two/src/pkg/b_test.mbt" to "///|\ntest \"in src\" {\n}\n",
    )

    private fun withWorkspace(test: (Path) -> Unit) {
        val root = Files.createTempDirectory("moon-run").toRealPath()
        try {
            workspace.forEach { (name, text) ->
                root.resolve(name).apply { parent.createDirectories() }.writeText(text)
            }
            test(root)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    private fun moonOutput(root: Path, vararg arguments: String): String? {
        val moon = toolchain.locate(MoonTool.MOON) ?: return null.also { println("SKIPPED: moon is not installed") }
        val command = GeneralCommandLine(moon.toString(), *arguments)
            .withWorkingDirectory(root)
            .withEnvironment(toolchain.processEnvironment())
            .withCharset(Charsets.UTF_8)
        return CapturingProcessHandler(command).runProcess(120_000).stdout
    }

    private fun parse(output: String): List<MoonTestEvent> {
        val parser = MoonTestOutputParser()
        return output.lines().flatMap(parser::line) + parser.end()
    }

    fun testBlockNumbersMatchMoonsOwn() = withWorkspace { root ->
        val outline = moonOutput(root, "test", "--outline") ?: return@withWorkspace
        val expected = Regex("""u/one a_test\.mbt:(\d+) index=(\d+)""").findAll(outline)
            .map { it.groupValues[2].toInt() to it.groupValues[1].toInt() }.toSet()
        val text = root.resolve("one/a_test.mbt").readText()
        val blocks = MoonBitSourceEntries.testBlocks(text)
        val found = blocks.map { block -> block.index to text.take(block.keywordOffset).count { it == '\n' } + 1 }
        // moon leaves skipped tests out of the outline, but still counts them.
        assertTrue(outline, expected.isNotEmpty() && found.containsAll(expected))
        assertEquals(4, blocks.size)
        assertEquals(3, expected.size)
    }

    fun testResultsAreReadFromRealOutput() = withWorkspace { root ->
        val output = moonOutput(root, "test", "-v") ?: return@withWorkspace
        val events = parse(output)
        val results = events.filterIsInstance<MoonTestEvent.Result>()
        assertEquals(
            output,
            setOf("passes", "#2 (line 18)", "has \"quotes\" and é", "in src"),
            results.map { it.name }.toSet(),
        )
        val failed = results.single { it.failure != null }
        assertTrue(failed.failure, failed.failure!!.contains("first line\nsecond line"))
        assertTrue(events.any { it is MoonTestEvent.Output && it.text == "printed by a test" })
        assertEquals(1, events.count { it is MoonTestEvent.Finished })

        // Every result leads back to its `test` line, including in a module with a source directory.
        val modules = MoonBitModules.find(root)
        results.forEach { result ->
            val line = modules.getValue(result.module).source.resolve(result.file).readText().lines()[result.line - 1]
            assertTrue("${result.name}: $line", line.startsWith("test"))
        }
    }

    fun testRunningOneTestByNumberRunsThatTest() = withWorkspace { root ->
        val last = MoonBitSourceEntries.testBlocks(root.resolve("one/a_test.mbt").readText()).last()
        val spec = MoonBitRunSpec(MoonCommand.TEST, "one/a_test.mbt", last.index, last.name!!)
        val output = moonOutput(root, *spec.commandLineArguments().toTypedArray()) ?: return@withWorkspace
        val results = parse(output).filterIsInstance<MoonTestEvent.Result>()
        assertEquals(output, listOf("has \"quotes\" and é"), results.map { it.name })
    }

    fun testCommandLines() {
        assertEquals(listOf("run", "."), MoonBitRunSpec().commandLineArguments())
        assertEquals(
            listOf("run", "--target", "js", "--release", "cmd/main", "--", "a b"),
            MoonBitRunSpec(
                MoonCommand.RUN, "cmd/main", target = "js", arguments = listOf("--release"),
                programArguments = listOf("a b"),
            ).commandLineArguments(),
        )
        assertEquals(listOf("test", "-v"), MoonBitRunSpec(MoonCommand.TEST).commandLineArguments())
        assertEquals(
            listOf("test", "-v", "a_test.mbt", "-i", "2"),
            MoonBitRunSpec(MoonCommand.TEST, "a_test.mbt", 2, programArguments = listOf("x")).commandLineArguments(),
        )
        assertEquals(listOf("build"), MoonBitRunSpec(MoonCommand.BUILD).commandLineArguments())
        assertEquals(listOf("check", "p"), MoonBitRunSpec(MoonCommand.CHECK, "p").commandLineArguments())
    }

    fun testANamedTestIsFollowedWhenTheFileChanges() {
        val before = "test \"a\" {}\ntest \"b\" {}\n"
        val spec = MoonBitRunSpec(MoonCommand.TEST, "x_test.mbt", 1, "b")
        fun index(text: String) = spec.currentTestIndex(MoonBitSourceEntries.testBlocks(text))
        assertEquals(1, index(before))
        assertEquals(2, index("test \"new\" {}\n$before"))
        assertNull(index("test \"a\" {}\n"))
        // With duplicate names the saved position decides; if it no longer matches, nothing is guessed.
        assertEquals(1, index("test \"b\" {}\ntest \"b\" {}\n"))
        assertNull(index("test \"b\" {}\ntest \"a\" {}\ntest \"b\" {}\n"))
    }

    fun testMainIsFoundOnlyAtTheTopLevel() {
        val text = "// fn main {}\nfn other() -> Unit {\n}\nasync fn main {\n  ()\n}\n"
        val main = MoonBitSourceEntries.mainFunction(text)!!
        assertEquals("fn main {\n  ()\n}", text.substring(main.first, main.last + 1))
        assertNull(MoonBitSourceEntries.mainFunction("fn mainly() -> Unit {}\n"))
    }

    fun testModuleRelativePositionsAllowSpacesInPaths() {
        val line = "failed: src/deep dir/b_test.mbt:3:5-3:22@u/c FAILED: `1 == 1`"
        val readings = MoonBitSourceLinkFilter.findRelative(line)
        val reading = readings.single { it.position.path == "src/deep dir/b_test.mbt" }
        assertEquals("u/c", reading.module)
        assertEquals(3 to 5, reading.position.line to reading.position.column)
        assertEquals(
            "src/deep dir/b_test.mbt:3:5-3:22@u/c",
            line.substring(reading.position.range.first, reading.position.range.last + 1),
        )
    }

    fun testColumnsCountCharactersNotUtf16Units() {
        val text = "first\n  \"\uD83D\uDE00\uD83D\uDE00\" x\nlast"
        assertEquals(text.indexOf('x'), MoonBitSourceLinkFilter.offsetOf(text, 2, 8))
        assertEquals(0, MoonBitSourceLinkFilter.offsetOf(text, 1, 1))
        // A column past the end stops at the end of its line.
        assertEquals(5, MoonBitSourceLinkFilter.offsetOf(text, 1, 99))
        assertNull(MoonBitSourceLinkFilter.offsetOf(text, 4, 1))
    }

    fun testSourcePositionsBecomeLinks() {
        listOf(
            "   ╭─[ /p/a b/x.mbt:3:7 ]" to "/p/a b/x.mbt",
            "expect test failed at /p/x_test.mbt:14:3-14:40" to "/p/x_test.mbt",
        ).forEach { (line, path) -> assertEquals(path, MoonBitSourceLinkFilter.findAbsolute(line)?.path) }
        assertEquals(14, MoonBitSourceLinkFilter.findAbsolute("at /p/x_test.mbt:14:3")!!.line)
        assertNull(MoonBitSourceLinkFilter.findAbsolute("Total tests: 1, passed: 1, failed: 0."))
        assertEmpty(MoonBitSourceLinkFilter.findRelative("Total tests: 1, passed: 1, failed: 0."))
        // An absolute path is left to the other pattern.
        assertEmpty(MoonBitSourceLinkFilter.findRelative("/p/x.mbt:1:2-1:3@u/m FAILED"))
    }
}
