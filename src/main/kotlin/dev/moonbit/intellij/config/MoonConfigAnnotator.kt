package dev.moonbit.intellij.config

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.execution.ExecutionException
import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.ExternalAnnotator
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.psi.PsiFile
import dev.moonbit.intellij.lsp.MoonBitProjectLayout
import dev.moonbit.intellij.settings.MoonBitSettings
import dev.moonbit.intellij.settings.MoonTool
import java.nio.file.Path

private val CHECKED_NAMES = setOf("moon.pkg", "moon.mod")

/**
 * Validates moon.pkg and moon.mod with `moon check --dry-run`; neither moon-lsp nor moonfmt reports
 * their errors. `moon` reads from disk, so a file is only checked while it has no unsaved edits.
 */
class MoonConfigAnnotator : ExternalAnnotator<MoonConfigAnnotator.Request, ConfigProblem>() {
    class Request(val file: CheckedFile, val root: Path)

    override fun collectInformation(file: PsiFile): Request? {
        val virtualFile = file.virtualFile ?: return null
        if (virtualFile.name !in CHECKED_NAMES || !virtualFile.isInLocalFileSystem) return null
        if (!MoonBitSettings.getInstance().state.configCheckEnabled) return null
        // moon works from the project's own files, so leave projects the user has not trusted alone.
        if (!TrustedProjects.isProjectTrusted(file.project)) return null
        val documents = FileDocumentManager.getInstance()
        val document = documents.getCachedDocument(virtualFile)
        if (document != null && documents.isDocumentUnsaved(document)) return null
        val root = MoonBitProjectLayout.findRoot(virtualFile) ?: return null
        return Request(describe(virtualFile, file.text), root.toNioPath())
    }

    private fun describe(file: VirtualFile, text: String) = CheckedFile(
        path = file.path,
        text = text,
        isModuleRoot = file.parent?.findChild("moon.mod") != null,
        extraBytesPerLineBreak = if (file.detectedLineSeparator == "\r\n") 1 else 0,
    )

    override fun doAnnotate(collectedInfo: Request): ConfigProblem? {
        val toolchain = MoonBitSettings.getInstance().toolchain()
        val moon = toolchain.locate(MoonTool.MOON) ?: return null // reported on the settings page
        val target = Path.of(PathManager.getSystemPath(), "moonbit-check")
        val output = try {
            MoonConfigCheck.run(MoonConfigCheck.command(moon, toolchain, collectedInfo.root, target))
        } catch (e: ExecutionException) {
            logger<MoonConfigAnnotator>().warn("Could not run moon check", e)
            null
        } ?: return null
        return MoonCheckOutput.problemFor(output, collectedInfo.file)
    }

    override fun apply(file: PsiFile, annotationResult: ConfigProblem?, holder: AnnotationHolder) {
        val problem = annotationResult ?: return
        val severity = if (problem.recognised) HighlightSeverity.ERROR else HighlightSeverity.WARNING
        val builder = holder.newAnnotation(severity, "moon check: ${problem.message}")
        val start = problem.start
        val end = problem.end
        if (start != null && end != null && end <= file.textLength) builder.range(TextRange(start, end))
        else builder.fileLevel()
        builder.create()
    }
}

/** Saving does not change the syntax tree, so ask for highlighting again once a manifest is on disk. */
class MoonConfigSaveListener(private val project: Project) : BulkFileListener {
    override fun after(events: List<VFileEvent>) {
        if (events.any { it.path.substringAfterLast('/') in CHECKED_NAMES }) {
            DaemonCodeAnalyzer.getInstance(project).restart("MoonBit configuration saved")
        }
    }
}
