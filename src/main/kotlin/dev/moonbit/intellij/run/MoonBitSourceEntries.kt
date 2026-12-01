package dev.moonbit.intellij.run

import dev.moonbit.intellij.lang.MoonBitLexer
import dev.moonbit.intellij.lang.MoonBitTokenTypes as T

/** A top-level `test` block. [index] is what `moon test -i` expects for its file. */
data class TestBlock(val index: Int, val name: String?, val keywordOffset: Int, val endOffset: Int)

/** The runnable things in a source file, found from its tokens alone. */
object MoonBitSourceEntries {
    /** `moon` numbers a file's test blocks in order, counting skipped ones. Doc tests are separate. */
    fun testBlocks(text: CharSequence): List<TestBlock> {
        val tokens = tokens(text)
        val starts = tokens.indices.filter { tokens[it].isTopLevelKeyword("test") }
        return starts.mapIndexed { index, position ->
            val keyword = tokens[position]
            val next = tokens.getOrNull(position + 1)
            val name = next?.takeIf { it.type == T.STRING }?.text?.removeSurrounding("\"")
            TestBlock(index, name, keyword.start, blockEnd(tokens, position, text.length))
        }
    }

    /** The span from the `fn` of `fn main` to its closing brace, or null if there is none. */
    fun mainFunction(text: CharSequence): IntRange? {
        val tokens = tokens(text)
        val position = tokens.indices.firstOrNull {
            tokens[it].isTopLevelKeyword("fn") && tokens.getOrNull(it + 1)?.text == "main"
        } ?: return null
        return tokens[position].start until blockEnd(tokens, position, text.length)
    }

    private class Token(val type: com.intellij.psi.tree.IElementType, val text: String, val start: Int, val depth: Int) {
        fun isTopLevelKeyword(word: String) = depth == 0 && type == T.KEYWORD && text == word
    }

    private fun tokens(text: CharSequence): List<Token> {
        val lexer = MoonBitLexer()
        lexer.start(text)
        val result = ArrayList<Token>()
        var depth = 0
        while (true) {
            val type = lexer.tokenType ?: break
            if (type != com.intellij.psi.TokenType.WHITE_SPACE && !T.COMMENTS.contains(type)) {
                if (type == T.RBRACE || type == T.RPAREN || type == T.RBRACKET) depth = maxOf(0, depth - 1)
                result.add(Token(type, text.substring(lexer.tokenStart, lexer.tokenEnd), lexer.tokenStart, depth))
                if (type == T.LBRACE || type == T.LPAREN || type == T.LBRACKET) depth++
            }
            lexer.advance()
        }
        return result
    }

    /** The offset just past the first top-level brace block that follows [from]. */
    private fun blockEnd(tokens: List<Token>, from: Int, length: Int): Int =
        tokens.asSequence().drop(from + 1)
            .firstOrNull { it.depth == 0 && it.type == T.RBRACE }
            ?.let { it.start + 1 } ?: length
}
