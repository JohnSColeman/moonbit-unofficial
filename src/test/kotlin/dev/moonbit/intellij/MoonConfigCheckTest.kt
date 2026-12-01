package dev.moonbit.intellij

import com.intellij.execution.process.CapturingProcessHandler
import dev.moonbit.intellij.config.CheckedFile
import dev.moonbit.intellij.config.ConfigProblem
import dev.moonbit.intellij.config.MoonCheckOutput
import dev.moonbit.intellij.config.MoonConfigCheck
import dev.moonbit.intellij.settings.MoonBitToolchain
import dev.moonbit.intellij.settings.MoonTool
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import org.junit.Assert
import java.io.File
import java.nio.file.Files

/** Runs the installed `moon`, so these also catch changes to its message formats. */
class MoonConfigCheckTest : BasePlatformTestCase() {
    private val toolchain = MoonBitToolchain("", emptyMap(), System.getenv(), System.getProperty("user.home"))

    private val valid = mapOf(
        "moon.mod" to "name = \"t/p\"\n",
        "p/moon.pkg" to "",
        "p/a.mbt" to "pub fn one() -> Int { 1 }\n",
    )

    /** Writes a project, runs the check, and returns what each of [targets] would show. */
    private fun check(overrides: Map<String, String>, vararg targets: String): List<ConfigProblem?> {
        val moon = toolchain.locate(MoonTool.MOON)
        if (moon == null) {
            println("SKIPPED: moon is not installed")
            return emptyList()
        }
        val root = Files.createTempDirectory("moon-config").toRealPath().toFile()
        val target = Files.createTempDirectory("moon-target")
        try {
            val files = valid + overrides
            files.forEach { (name, text) -> File(root, name).apply { parentFile.mkdirs() }.writeText(text) }
            val command = MoonConfigCheck.command(moon, toolchain, root.toPath(), target)
            val output = MoonConfigCheck.failureOutput(CapturingProcessHandler(command).runProcess(30_000))
            val created = root.walkTopDown().filter { it.isFile }.map { it.relativeTo(root).invariantSeparatorsPath }
            assertEquals("the check must not write into the project", files.keys, created.toSet())
            return targets.map { name ->
                val file = File(root, name)
                output?.let {
                    MoonCheckOutput.problemFor(
                        it, CheckedFile(file.invariantSeparatorsPath, file.readText(), file.parentFile == root),
                    )
                }
            }
        } finally {
            root.deleteRecursively()
            target.toFile().deleteRecursively()
        }
    }

    /** Asserts that [path] gets a positioned error over [underlined] with [message] in it. */
    private fun assertProblem(path: String, text: String, underlined: String?, message: String, more: Map<String, String> = emptyMap()) {
        val result = check(more + (path to text), path)
        if (result.isEmpty()) return
        val problem = result.single()
        Assert.assertNotNull("no problem for $text", problem)
        assertTrue("$problem", problem!!.recognised && message in problem.message)
        assertEquals("$problem", underlined, problem.start?.let { text.substring(it, problem.end!!) })
    }

    fun testValidProjectHasNoProblems() {
        val result = check(emptyMap(), "moon.mod", "p/moon.pkg")
        assertTrue(result.all { it == null })
    }

    fun testMissingComma() =
        assertProblem("p/moon.pkg", "import {\n  \"t/p/a\" \"t/p/b\",\n}\n", "\"t/p/b\"", "unexpected token")

    fun testUnclosedBrace() = assertProblem("p/moon.pkg", "import {\n  \"t/p/a\",\n", ",", "<EOF>")

    fun testPositionsAreConvertedFromUtf8Bytes() {
        assertProblem("p/moon.pkg", "import {\n  \"é😀é\" \"b\",\n}\n", "\"b\"", "unexpected token")
        assertProblem("p/moon.pkg", "// é😀é\n!\n", "!", "Lexing error")
    }

    fun testUnknownSettingAndWrongValue() {
        assertProblem("p/moon.pkg", "optionz(\n  \"is-main\": true,\n)\n", "optionz", "Unexpected key")
        assertProblem("p/moon.pkg", "pkgtype(kind: 42)\n", "pkgtype", "invalid `pkgtype`")
    }

    fun testMissingImport() {
        assertProblem("p/moon.pkg", "import {\n  \"no/such/pkg\",\n}\n", "\"no/such/pkg\"", "Cannot find import")
        assertProblem("moon.pkg", "import {\n  \"no/such\",\n}\n", "\"no/such\"", "Cannot find import",
            mapOf("a.mbt" to "pub fn two() -> Int { 2 }\n"))
    }

    fun testImportLoop() = assertProblem(
        "p/moon.pkg", "import { \"t/p/q\" }\n", "\"t/p/q\"", "Import loop",
        mapOf("q/moon.pkg" to "import { \"t/p/p\" }\n", "q/a.mbt" to "pub fn q() -> Int { 1 }\n"),
    )

    fun testModuleFileErrors() {
        assertProblem("moon.mod", "name = \"t/p\"\nbogus = 1\n", "bogus", "Unexpected key")
        assertProblem("moon.mod", "name = \"t/p\"\nversion = \"abc\"\n", "version", "bad format")
        assertProblem("moon.mod", "name = 5\n", "name", "expected a string")
        assertProblem("moon.mod", "version = \"0.1.0\"\n", null, "missing field `name`")
        assertProblem("moon.mod", "name = \n", "=", "unexpected token")
        assertProblem(
            "moon.mod", "name = \"t/p\"\nimport {\n  \"nobody/nothing/v9@9.9.9\",\n}\n",
            "\"nobody/nothing/v9@9.9.9\"", "not found",
        )
    }

    fun testErrorsStayOnTheFileThatCausedThem() {
        val brokenPackage = check(mapOf("p/moon.pkg" to "!", "q/moon.pkg" to "", "q/a.mbt" to ""), "q/moon.pkg", "moon.mod")
        assertTrue("$brokenPackage", brokenPackage.all { it == null })
        val brokenModule = check(mapOf("moon.mod" to "name = \n"), "p/moon.pkg")
        assertTrue("$brokenModule", brokenModule.all { it == null })
    }

    fun testUnknownMessageIsPassedOn() {
        val file = CheckedFile("/x/moon.pkg", "", true)
        val problem = MoonCheckOutput.problemFor("Error: Something new\n\nCaused by:\n    0: a novel failure\n", file)
        assertEquals(ConfigProblem("a novel failure", null, null, recognised = false), problem)
    }
}
