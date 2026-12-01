package dev.moonbit.intellij

import com.intellij.execution.process.CapturingProcessHandler
import com.intellij.ide.wizard.language.LanguageGeneratorNewProjectWizard
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import dev.moonbit.intellij.project.MoonBitNewProjectWizard
import dev.moonbit.intellij.project.MoonBitProjectException
import dev.moonbit.intellij.project.MoonBitProjectTemplate
import dev.moonbit.intellij.settings.MoonBitToolchain
import dev.moonbit.intellij.settings.MoonTool
import com.intellij.execution.configurations.GeneralCommandLine
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** Those that create projects run the installed `moon`. */
class MoonBitProjectTemplateTest : BasePlatformTestCase() {
    private val toolchain = MoonBitToolchain("", emptyMap(), System.getenv(), System.getProperty("user.home"))

    private fun withDirectory(test: (Path) -> Unit) {
        val directory = Files.createTempDirectory("moonbit-project").toRealPath()
        try {
            test(directory)
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    private fun moonInstalled(): Boolean =
        (toolchain.locate(MoonTool.MOON) != null).also { if (!it) println("SKIPPED: moon is not installed") }

    fun testWizardIsRegistered() {
        assertTrue(LanguageGeneratorNewProjectWizard.EP_NAME.extensionList.any { it is MoonBitNewProjectWizard })
    }

    fun testModuleAndUserNames() {
        listOf("hello", "_x", "my-proj_1").forEach { assertNull(it, MoonBitProjectTemplate.moduleNameError(it)) }
        listOf("", "1abc", "-a", "a b", "a.b", "a/b", "héllo").forEach {
            assertNotNull(it, MoonBitProjectTemplate.moduleNameError(it))
        }
        listOf("", "alice", "1a_b-c").forEach { assertNull(it, MoonBitProjectTemplate.userNameError(it)) }
        assertNotNull(MoonBitProjectTemplate.userNameError("bad user"))
    }

    fun testCreatesAProjectThatPassesMoonCheck() {
        if (!moonInstalled()) return
        withDirectory { directory ->
            // What the IDE may have put there before the files are generated.
            directory.resolve(".idea").createDirectories()

            MoonBitProjectTemplate.create(toolchain, directory, "hello", "alice")

            assertTrue(directory.resolve("moon.mod").readText().contains("name = \"alice/hello\""))
            assertTrue(directory.resolve("moon.pkg").exists())
            assertTrue(directory.resolve("cmd/main/main.mbt").exists())
            assertFalse("the wizard decides about Git", directory.resolve(".git").exists())
            val hook = directory.resolve(".githooks/pre-commit")
            if (hook.exists()) assertTrue(Files.isExecutable(hook))

            val check = GeneralCommandLine(toolchain.locate(MoonTool.MOON).toString(), "check")
                .withWorkingDirectory(directory)
                .withEnvironment(toolchain.processEnvironment())
            val output = CapturingProcessHandler(check).runProcess(60_000)
            assertEquals(output.stderr, 0, output.exitCode)
        }
    }

    fun testExistingFilesAreKept() {
        if (!moonInstalled()) return
        withDirectory { directory ->
            directory.resolve("README.md").writeText("mine\n")
            directory.resolve(".gitignore").writeText("secret.txt\n_build/")

            MoonBitProjectTemplate.create(toolchain, directory, "hello", "")

            assertEquals("mine\n", directory.resolve("README.md").readText())
            val ignored = directory.resolve(".gitignore").readText().lines()
            assertEquals("secret.txt", ignored.first())
            assertEquals(1, ignored.count { it == "_build/" })
            assertTrue(".mooncakes/" in ignored)
        }
    }

    fun testAnExistingMoonBitProjectIsLeftAlone() {
        withDirectory { directory ->
            directory.resolve("moon.mod.json").writeText("{}")
            try {
                MoonBitProjectTemplate.create(toolchain, directory, "hello", "")
                fail("expected a refusal")
            } catch (e: MoonBitProjectException) {
                assertTrue(e.message!!.contains("already contains a MoonBit project"))
            }
            assertEquals(listOf("moon.mod.json"), directory.toFile().list()!!.toList())
        }
    }

    fun testAFailureFromMoonIsReported() {
        if (!moonInstalled()) return
        withDirectory { directory ->
            try {
                MoonBitProjectTemplate.create(toolchain, directory, "bad name", "")
                fail("expected moon to refuse the name")
            } catch (e: MoonBitProjectException) {
                assertTrue(e.message, e.message!!.contains("invalid characters"))
            }
            assertEquals(0, directory.toFile().list()!!.size)
        }
    }
}
