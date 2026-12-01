package dev.moonbit.intellij.config

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.CapturingProcessHandler
import com.intellij.execution.process.ProcessOutput
import com.intellij.openapi.progress.ProgressManager
import dev.moonbit.intellij.settings.MoonBitToolchain
import java.nio.file.Path

object MoonConfigCheck {
    private const val TIMEOUT_MILLIS = 20_000

    /**
     * `--dry-run` reads every manifest and resolves imports without compiling anything. `--frozen`
     * stops it fetching dependencies, and the target directory outside the project keeps the
     * project untouched.
     */
    fun command(moon: Path, toolchain: MoonBitToolchain, root: Path, targetDirectory: Path): GeneralCommandLine =
        GeneralCommandLine(
            moon.toString(), "check", "--dry-run", "--frozen", "--target-dir", targetDirectory.toString(),
        )
            .withWorkingDirectory(root)
            .withEnvironment(toolchain.processEnvironment())
            .withCharset(Charsets.UTF_8)

    /** The error output of a failed run; null when the configuration is fine or the run was cut short. */
    fun failureOutput(output: ProcessOutput): String? =
        output.stderr.takeIf { !output.isTimeout && !output.isCancelled && output.exitCode != 0 }

    fun run(command: GeneralCommandLine): String? {
        val handler = CapturingProcessHandler(command)
        val indicator = ProgressManager.getInstance().progressIndicator
        val output =
            if (indicator != null) handler.runProcessWithProgressIndicator(indicator, TIMEOUT_MILLIS)
            else handler.runProcess(TIMEOUT_MILLIS)
        return failureOutput(output)
    }
}
