package dev.moonbit.intellij.project

import com.intellij.ide.util.projectWizard.ModuleBuilder
import com.intellij.ide.util.projectWizard.WizardContext
import com.intellij.ide.wizard.AbstractNewProjectWizardStep
import com.intellij.ide.wizard.NewProjectWizardBaseData
import com.intellij.ide.wizard.NewProjectWizardBaseData.Companion.baseData
import com.intellij.ide.wizard.NewProjectWizardStep
import com.intellij.ide.wizard.language.LanguageGeneratorNewProjectWizard
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.module.ModuleType
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.openapi.roots.ModifiableRootModel
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.ui.dsl.builder.COLUMNS_MEDIUM
import com.intellij.ui.dsl.builder.Panel
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.columns
import dev.moonbit.intellij.lang.MoonBitIcons
import dev.moonbit.intellij.settings.MoonBitConfigurable
import dev.moonbit.intellij.settings.MoonBitSettings
import dev.moonbit.intellij.settings.MoonTool
import java.nio.file.Path
import javax.swing.Icon

/** File | New | Project | MoonBit */
class MoonBitNewProjectWizard : LanguageGeneratorNewProjectWizard {
    override val name: String = "MoonBit"
    override val icon: Icon get() = MoonBitIcons.FILE
    override val ordinal: Int = 900

    override fun createStep(parent: NewProjectWizardStep): NewProjectWizardStep = MoonBitNewProjectStep(parent)
}

/** The MoonBit options shown below the wizard's own name, location and Git fields. */
private class MoonBitNewProjectStep(parent: NewProjectWizardStep) : AbstractNewProjectWizardStep(parent) {
    private val base: NewProjectWizardBaseData = checkNotNull(parent.baseData)

    /** Follows the project name until the user types something else. */
    private val moduleNameProperty = propertyGraph.lazyProperty { base.name }
        .apply { dependsOn(base.nameProperty) { base.name } }
    private val userNameProperty = propertyGraph.property("")

    override fun setupUI(builder: Panel) {
        with(builder) {
            row("Module name:") {
                textField()
                    .bindText(moduleNameProperty)
                    .columns(COLUMNS_MEDIUM)
                    .validationOnInput { field ->
                        MoonBitProjectTemplate.moduleNameError(field.text.trim())?.let { error(it) }
                    }
                    .validationOnApply { field ->
                        val problem = MoonBitProjectTemplate.moduleNameError(field.text.trim())
                            ?: "The moon tool was not found. Set the toolchain directory in MoonBit settings."
                                .takeIf { MoonBitSettings.getInstance().toolchain().locate(MoonTool.MOON) == null }
                        problem?.let { error(it) }
                    }
            }
            row("User name:") {
                textField()
                    .bindText(userNameProperty)
                    .columns(COLUMNS_MEDIUM)
                    .comment("Your mooncakes.io user name. If empty, moon chooses one.")
                    .validationOnInput { field ->
                        MoonBitProjectTemplate.userNameError(field.text.trim())?.let { error(it) }
                    }
                    .validationOnApply { field ->
                        MoonBitProjectTemplate.userNameError(field.text.trim())?.let { error(it) }
                    }
            }
            row {
                link("MoonBit toolchain settings…") {
                    ShowSettingsUtil.getInstance().showSettingsDialog(null, MoonBitConfigurable::class.java)
                }
            }
        }
    }

    override fun setupProject(project: Project) {
        val directory = Path.of(base.path, base.name)
        val toolchain = MoonBitSettings.getInstance().toolchain()
        val moduleName = moduleNameProperty.get().trim()
        val userName = userNameProperty.get().trim()
        var failure: String? = null
        ProgressManager.getInstance().runProcessWithProgressSynchronously(
            {
                try {
                    MoonBitProjectTemplate.create(toolchain, directory, moduleName, userName)
                } catch (e: MoonBitProjectException) {
                    failure = e.message
                }
            },
            "Creating MoonBit Project", false, project,
        )
        LocalFileSystem.getInstance().refreshAndFindFileByNioFile(directory)
            ?.let { VfsUtil.markDirtyAndRefresh(false, true, true, it) }

        // Without a module the project view would be empty.
        val moduleBuilder = MoonBitModuleBuilder().apply {
            name = base.name
            contentEntryPath = directory.toString()
            moduleFilePath = directory.resolve("${base.name}.iml").toString()
        }
        moduleBuilder.commit(project)

        val problem = failure
        if (problem != null) {
            NotificationGroupManager.getInstance().getNotificationGroup("MoonBit")
                .createNotification("MoonBit project files were not created", problem, NotificationType.ERROR)
                .notify(project)
            return
        }
        // Runs on the UI thread once the new project's window is ready for editors.
        ToolWindowManager.getInstance(project).invokeLater {
            LocalFileSystem.getInstance().refreshAndFindFileByNioFile(directory.resolve("cmd/main/main.mbt"))
                ?.let { FileEditorManager.getInstance(project).openFile(it, true) }
        }
    }
}

/** A plain module covering the project directory, with moon's build output excluded. */
class MoonBitModuleBuilder : ModuleBuilder() {
    override fun getModuleType(): ModuleType<*> = ModuleType.EMPTY

    override fun setupRootModel(modifiableRootModel: ModifiableRootModel) {
        val entry = doAddContentEntry(modifiableRootModel) ?: return
        entry.addExcludeFolder("${entry.url}/_build")
    }
}
