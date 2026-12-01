package dev.moonbit.intellij.run

/** Something learned from a line of `moon test -v` output. */
sealed interface MoonTestEvent {
    data class Result(
        val module: String,
        /** Relative to the module's source directory. */
        val file: String,
        val line: Int,
        val name: String,
        /** Null when the test passed. */
        val failure: String?,
    ) : MoonTestEvent

    /** Text that is not part of a result, such as what a test printed. */
    data class Output(val text: String) : MoonTestEvent

    /** The summary line that ends the results for one target. */
    data class Finished(val text: String) : MoonTestEvent
}

/**
 * Reads the standard output of `moon test -v`, one line at a time. A failure message may span
 * several lines, so a failed result is only complete at the next result, the summary, or the end.
 */
class MoonTestOutputParser {
    private var pending: MoonTestEvent.Result? = null
    private val message = StringBuilder()

    fun line(line: String): List<MoonTestEvent> {
        val result = RESULT.matchEntire(line)
        if (result != null) {
            val (module, file, number, name, index, status, rest) = result.destructured
            val parsed = MoonTestEvent.Result(
                module, file, number.toInt(),
                if (index.isEmpty()) unescape(name) else "#$index (line $number)",
                failure = null,
            )
            val earlier = end()
            if (status == "ok") return earlier + parsed
            pending = parsed
            message.append(rest.removePrefix(":").trim())
            return earlier
        }
        if (SUMMARY.containsMatchIn(line)) return end() + MoonTestEvent.Finished(line)
        if (pending == null) return listOf(MoonTestEvent.Output(line))
        if (message.isNotEmpty()) message.append('\n')
        message.append(line)
        return emptyList()
    }

    /** Completes any failure still collecting its message. */
    fun end(): List<MoonTestEvent> {
        val result = pending ?: return emptyList()
        pending = null
        val text = message.toString().trimEnd()
        message.clear()
        return listOf(result.copy(failure = text))
    }

    private companion object {
        val RESULT = Regex("""\[([^\]]+)] test (.+?):(\d+) \((?:"(.*)"|#(\d+))\) (ok|failed)(.*)""")
        val SUMMARY = Regex("""^Total tests: \d+, passed: \d+, failed: \d+\.""")

        /** `moon` prints a quote in a test name as `\\\"`. */
        fun unescape(name: String) = name.replace("""\\\"""", "\"")
    }
}
