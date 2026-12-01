package dev.moonbit.intellij

import dev.moonbit.intellij.format.MoonBitFormattingService
import dev.moonbit.intellij.lang.MoonBitLexer
import dev.moonbit.intellij.settings.MoonBitToolchain
import dev.moonbit.intellij.settings.MoonTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MoonBitToolchainTest {
    @Rule
    @JvmField
    val temp = TemporaryFolder()

    private fun executable(path: String): File = File(temp.root, path).apply {
        parentFile.mkdirs()
        writeText("")
        setExecutable(true)
    }

    private fun toolchain(home: String = "", overrides: Map<MoonTool, String> = emptyMap(), env: Map<String, String> = emptyMap()) =
        MoonBitToolchain(home, overrides, env, temp.root.path, windows = false)

    @Test
    fun findsDefaultHomeThenPath() {
        val onPath = executable("elsewhere/moon")
        val env = mapOf("PATH" to onPath.parent)
        assertEquals(onPath.toPath(), toolchain(env = env).locate(MoonTool.MOON))
        val inHome = executable(".moon/bin/moon")
        assertEquals(inHome.toPath(), toolchain(env = env).locate(MoonTool.MOON))
    }

    @Test
    fun explicitSettingsDoNotFallBack() {
        executable(".moon/bin/moon-lsp")
        assertNull(toolchain(overrides = mapOf(MoonTool.MOON_LSP to "/no/such/file")).locate(MoonTool.MOON_LSP))
        assertNull(toolchain(home = "/no/such/dir").locate(MoonTool.MOON_LSP))
    }

    @Test
    fun onlyBadTypedPathsAreRejected() {
        assertNull(toolchain().configurationError())
        val moon = executable("tools/moon")
        assertNull(toolchain(home = temp.root.path, overrides = mapOf(MoonTool.MOON to " ${moon.path} ")).configurationError())
        assertEquals(
            "The MoonBit toolchain directory does not exist: /no/such/dir",
            toolchain(home = "/no/such/dir").configurationError(),
        )
        // A directory, a missing file and a file without execute permission are all unusable.
        val plain = File(temp.root, "plain").apply { writeText("") }
        for (bad in listOf(temp.root.path, "/no/such/file", plain.path)) {
            assertEquals(
                "The moonfmt path is not an executable file: $bad",
                toolchain(overrides = mapOf(MoonTool.MOONFMT to bad)).configurationError(),
            )
        }
    }

    @Test
    fun overridesReachTheProcessEnvironment() {
        val compiler = executable("custom/moonc")
        val environment = toolchain(overrides = mapOf(MoonTool.MOONC to compiler.path), env = mapOf("PATH" to "/usr/bin"))
            .processEnvironment()
        assertEquals(compiler.path, environment["MOONC_OVERRIDE"])
        assertEquals(listOf(compiler.parent, "/usr/bin"), environment.getValue("PATH").split(File.pathSeparator))
        assertNull(environment["MOON_HOME"])
    }

    @Test
    fun formatterFileTypes() {
        assertEquals("pkg", MoonBitFormattingService.fileTypeArgument("moon.pkg"))
        assertEquals("mbt", MoonBitFormattingService.fileTypeArgument("a.mbt"))
        assertNull(MoonBitFormattingService.fileTypeArgument("a.mbti"))
    }

    private fun lex(text: String): List<String> {
        val lexer = MoonBitLexer()
        lexer.start(text)
        return generateSequence {
            lexer.tokenType?.let { type -> "$type ${lexer.tokenText}".also { lexer.advance() } }
        }.filterNot { it.startsWith("WHITE_SPACE") }.map { it.removePrefix("MoonBit:") }.toList()
    }

    @Test
    fun lexesTrickyTokens() {
        assertEquals(listOf("NUMBER 0", "OPERATOR ..<", "NUMBER 10"), lex("0..<10"))
        assertEquals(listOf("STRING \"a\\{f(\"}\")}b\""), lex("\"a\\{f(\"}\")}b\""))
        assertEquals(listOf("PACKAGE_REF @a/b", ". .", "UPPER_IDENT T"), lex("@a/b.T"))
        assertEquals(listOf("CHAR b'\\''", "UNTERMINATED_STRING \"x"), lex("b'\\'' \"x"))
    }

    @Test
    fun lexerCoversEveryCharacterOfDamagedInput() {
        for (input in listOf("\"\\", "'\\", "\"\\{", "#", "$", "@", "0x", "re\"", "`€")) {
            val lexer = MoonBitLexer()
            lexer.start(input)
            var offset = 0
            while (lexer.tokenType != null) {
                assertEquals(input, offset, lexer.tokenStart)
                assert(lexer.tokenEnd > offset) { input }
                offset = lexer.tokenEnd
                lexer.advance()
            }
            assertEquals(input, input.length, offset)
        }
    }
}
