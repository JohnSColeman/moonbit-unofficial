package dev.moonbit.intellij

import com.intellij.ide.util.projectWizard.WizardContext
import com.intellij.ide.wizard.NewProjectWizardBaseStep
import com.intellij.ide.wizard.RootNewProjectWizardStep
import com.intellij.openapi.module.ModuleManager
import com.intellij.openapi.roots.ModuleRootManager
import com.intellij.testFramework.HeavyPlatformTestCase
import com.intellij.ui.dsl.builder.panel
import dev.moonbit.intellij.project.MoonBitNewProjectWizard
import dev.moonbit.intellij.settings.MoonBitSettings
import dev.moonbit.intellij.settings.MoonTool
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.io.path.readText

/** Drives the wizard step as the New Project dialog does, without showing the dialog. */
class MoonBitNewProjectWizardTest : HeavyPlatformTestCase() {
    fun testFinishingTheWizardCreatesTheModuleAndFiles() {
        if (MoonBitSettings.getInstance().toolchain().locate(MoonTool.MOON) == null) {
            println("SKIPPED: moon is not installed")
            return
        }
        val parent = Files.createTempDirectory("moonbit-wizard").toRealPath()
        try {
            val root = RootNewProjectWizardStep(WizardContext(null, testRootDisposable))
            val base = NewProjectWizardBaseStep(root)
            val step = MoonBitNewProjectWizard().createStep(base)
            panel {
                base.setupUI(this)
                step.setupUI(this)
            }
            base.path = parent.toString()
            base.name = "wizard-demo"

            step.setupProject(project)

            val directory = parent.resolve("wizard-demo")
            // The module name was not typed, so it follows the project name.
            assertTrue(directory.resolve("moon.mod").readText().contains("/wizard-demo\""))
            assertTrue(directory.resolve("cmd/main/main.mbt").exists())

            val module = ModuleManager.getInstance(project).modules.single { it.name == "wizard-demo" }
            val entry = ModuleRootManager.getInstance(module).contentEntries.single()
            assertTrue(entry.url, entry.url.endsWith("/wizard-demo"))
            assertEquals(listOf("${entry.url}/_build"), entry.excludeFolderUrls.toList())
        } finally {
            parent.toFile().deleteRecursively()
        }
    }
}
