package dev.moonbit.intellij.actions

import com.intellij.ide.actions.CreateFileFromTemplateAction
import com.intellij.ide.actions.CreateFileFromTemplateDialog
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiDirectory
import dev.moonbit.intellij.lang.MoonBitIcons

class NewMoonBitFileAction :
    CreateFileFromTemplateAction("MoonBit File", "Create a new MoonBit file", MoonBitIcons.FILE), DumbAware {
    override fun buildDialog(project: Project, directory: PsiDirectory, builder: CreateFileFromTemplateDialog.Builder) {
        builder.setTitle("New MoonBit File")
            .addKind("Source file", MoonBitIcons.FILE, "MoonBit File")
            .addKind("Test file", MoonBitIcons.FILE, "MoonBit Test")
    }

    override fun getActionName(directory: PsiDirectory?, newName: String, templateName: String?) =
        "Create MoonBit File $newName"
}
