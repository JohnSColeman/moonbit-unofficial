package dev.moonbit.intellij.run

enum class MoonCommand(val word: String, val label: String) {
    RUN("run", "Run"),
    TEST("test", "Test"),
    BUILD("build", "Build"),
    CHECK("check", "Check"),
}

/** What to ask `moon` to do. Immutable and free of IDE state. */
data class MoonBitRunSpec(
    val command: MoonCommand = MoonCommand.RUN,
    /** A package directory or file, relative to the working directory. Empty means everything. */
    val path: String = "",
    /** The test block to run within the file named by [path]. */
    val testIndex: Int? = null,
    /** The block's name as written in the source, used to follow it when the file is edited. */
    val testName: String = "",
    /** Empty means the module's default. */
    val target: String = "",
    val arguments: List<String> = emptyList(),
    val programArguments: List<String> = emptyList(),
) {
    fun commandLineArguments(): List<String> = buildList {
        add(command.word)
        // -v makes `moon test` print a line for every test, which the results tree needs.
        if (command == MoonCommand.TEST) add("-v")
        if (target.isNotEmpty()) addAll(listOf("--target", target))
        addAll(arguments)
        // `moon run` requires a package; the root package is ".".
        if (path.isNotEmpty()) add(path) else if (command == MoonCommand.RUN) add(".")
        if (command == MoonCommand.TEST && testIndex != null) addAll(listOf("-i", testIndex.toString()))
        if (command == MoonCommand.RUN && programArguments.isNotEmpty()) {
            add("--")
            addAll(programArguments)
        }
    }

    /**
     * The current index of the selected test, given the file as it is now. A named test is found by
     * name, so adding tests above it does not run a different one. Null when it no longer exists.
     */
    fun currentTestIndex(blocks: List<TestBlock>): Int? {
        if (testName.isEmpty()) return testIndex
        val matches = blocks.filter { it.name == testName }
        return matches.firstOrNull { it.index == testIndex }?.index ?: matches.singleOrNull()?.index
    }

    fun suggestedName(): String {
        val file = path.substringAfterLast('/')
        return when {
            testName.isNotEmpty() -> "Test $testName"
            testIndex != null -> "Test $file #$testIndex"
            command == MoonCommand.TEST && path.isEmpty() -> "All MoonBit tests"
            path.isEmpty() || path == "." -> "${command.label} MoonBit project"
            else -> "${command.label} $path"
        }
    }

    companion object {
        val TARGETS = listOf("", "wasm-gc", "wasm", "js", "native", "llvm")
    }
}
