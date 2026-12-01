package dev.moonbit.intellij.format

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.CapturingProcessHandler
import com.intellij.formatting.service.AsyncDocumentFormattingService
import com.intellij.formatting.service.AsyncFormattingRequest
import com.intellij.formatting.service.FormattingService
import com.intellij.psi.PsiFile
import dev.moonbit.intellij.lang.MoonBitFile
import dev.moonbit.intellij.settings.MoonBitSettings
import dev.moonbit.intellij.settings.MoonTool

/** Reformat Code, backed by `moonfmt` reading the unsaved editor text from standard input. */
class MoonBitFormattingService : AsyncDocumentFormattingService() {
    override fun getFeatures(): Set<FormattingService.Feature> = emptySet()

    override fun canFormat(file: PsiFile) = file is MoonBitFile && fileTypeArgument(file.name) != null

    override fun getNotificationGroupId() = "MoonBit"

    override fun getName() = "moonfmt"

    override fun createFormattingTask(request: AsyncFormattingRequest): FormattingTask? {
        val file = request.context.containingFile
        val fileType = fileTypeArgument(file.name) ?: return null
        val toolchain = MoonBitSettings.getInstance().toolchain()
        val formatter = toolchain.locate(MoonTool.MOONFMT)
        if (formatter == null) {
            request.onError("MoonBit", "moonfmt was not found. Check Settings | Languages & Frameworks | MoonBit.")
            return null
        }
        val command = GeneralCommandLine(formatter.toString(), "-file-type", fileType, "-")
            .withEnvironment(toolchain.processEnvironment())
            .withCharset(Charsets.UTF_8)
        val text = request.documentText

        return object : FormattingTask {
            @Volatile
            private var handler: CapturingProcessHandler? = null

            override fun run() {
                try {
                    val process = CapturingProcessHandler(command).also { handler = it }
                    process.processInput.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    val output = process.runProcess(TIMEOUT_MILLIS)
                    when {
                        output.isCancelled -> Unit
                        output.isTimeout -> request.onError("MoonBit", "moonfmt timed out.")
                        output.exitCode != 0 -> request.onError("MoonBit", output.stderr.ifBlank { output.stdout })
                        else -> request.onTextReady(output.stdout)
                    }
                } catch (e: com.intellij.execution.ExecutionException) {
                    request.onError("MoonBit", e.message.orEmpty())
                } catch (e: java.io.IOException) {
                    request.onError("MoonBit", e.message.orEmpty())
                }
            }

            override fun cancel(): Boolean {
                handler?.destroyProcess()
                return true
            }

            override fun isRunUnderProgress() = true
        }
    }

    companion object {
        private const val TIMEOUT_MILLIS = 15_000

        /** moonfmt's `-file-type` value, or null for files it does not format. */
        fun fileTypeArgument(fileName: String): String? = when {
            fileName == "moon.pkg" -> "pkg"
            fileName == "moon.mod" -> "mod"
            fileName.endsWith(".mbt") -> "mbt"
            fileName.endsWith(".mbtx") -> "mbtx"
            else -> null
        }
    }
}
