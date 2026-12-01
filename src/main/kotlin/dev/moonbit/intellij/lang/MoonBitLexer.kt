package dev.moonbit.intellij.lang

import com.intellij.lexer.LexerBase
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import dev.moonbit.intellij.lang.MoonBitTokenTypes as T

/**
 * Hand-written lexer. No MoonBit token spans a line (there are no block comments, and multi-line
 * strings are written one `#|` / `$|` line at a time), so it is stateless and safe to restart at
 * any token boundary.
 */
class MoonBitLexer : LexerBase() {
    private var buffer: CharSequence = ""
    private var end = 0
    private var start = 0
    private var tokenEnd = 0
    private var type: IElementType? = null

    override fun start(buffer: CharSequence, startOffset: Int, endOffset: Int, initialState: Int) {
        this.buffer = buffer
        this.end = endOffset
        this.start = startOffset
        this.tokenEnd = startOffset
        advance()
    }

    override fun getState() = 0
    override fun getTokenType() = type
    override fun getTokenStart() = start
    override fun getTokenEnd() = tokenEnd
    override fun getBufferSequence() = buffer
    override fun getBufferEnd() = end

    override fun advance() {
        start = tokenEnd
        if (start >= end) {
            type = null
            return
        }
        type = scan()
    }

    private fun at(i: Int): Char = if (i < end) buffer[i] else '\u0000'

    private fun scanWhile(from: Int, predicate: (Char) -> Boolean): Int {
        var i = from
        while (i < end && predicate(buffer[i])) i++
        return i
    }

    private fun isIdentStart(c: Char) = c == '_' || c.isLetter() || Character.isSurrogate(c)
    private fun isIdentPart(c: Char) = isIdentStart(c) || c.isDigit()
    private fun isNewline(c: Char) = c == '\n' || c == '\r'

    private fun token(type: IElementType, to: Int): IElementType {
        tokenEnd = to
        return type
    }

    private fun scan(): IElementType {
        val c = buffer[start]
        val next = at(start + 1)
        return when {
            c.isWhitespace() -> token(TokenType.WHITE_SPACE, scanWhile(start + 1) { it.isWhitespace() })
            c == '/' && next == '/' -> {
                val to = scanWhile(start + 2) { !isNewline(it) }
                token(if (at(start + 2) == '/') T.DOC_COMMENT else T.LINE_COMMENT, to)
            }
            (c == '#' || c == '$') && next == '|' ->
                token(T.MULTILINE_STRING, scanWhile(start + 2) { !isNewline(it) })
            c == '#' && isIdentStart(next) ->
                token(T.ATTRIBUTE, scanWhile(start + 1) { isIdentPart(it) || it == '.' })
            c == '"' -> string(start + 1)
            c == '\'' -> char(start + 1)
            // b"bytes", b'x' and re"regex" literals
            c == 'b' && next == '"' -> string(start + 2)
            c == 'b' && next == '\'' -> char(start + 2)
            c == 'r' && next == 'e' && at(start + 2) == '"' -> string(start + 3)
            c.isDigit() -> number()
            c == '@' && isIdentStart(next) -> packageRef()
            isIdentStart(c) -> identifier()
            else -> punctuation(c, next)
        }
    }

    private fun identifier(): IElementType {
        val to = scanWhile(start + 1, ::isIdentPart)
        val text = buffer.subSequence(start, to).toString()
        val type = when {
            text in T.KEYWORDS -> T.KEYWORD
            text.trimStart('_').firstOrNull()?.isUpperCase() == true -> T.UPPER_IDENT
            else -> T.LOWER_IDENT
        }
        return token(type, to)
    }

    /** `@list`, `@moonbitlang/core/list` */
    private fun packageRef(): IElementType {
        var i = scanWhile(start + 1, ::isIdentPart)
        while ((at(i) == '/' || at(i) == '-') && isIdentStart(at(i + 1))) i = scanWhile(i + 2, ::isIdentPart)
        return token(T.PACKAGE_REF, i)
    }

    private fun number(): IElementType {
        var i = start + 1
        val radix = at(i).lowercaseChar()
        if (buffer[start] == '0' && (radix == 'x' || radix == 'o' || radix == 'b')) {
            i++
        }
        val hex = radix == 'x' && buffer[start] == '0'
        while (i < end) {
            val c = buffer[i]
            val exponent = if (hex) c == 'p' || c == 'P' else c == 'e' || c == 'E'
            when {
                exponent && (at(i + 1) == '+' || at(i + 1) == '-') -> i += 2
                c.isLetterOrDigit() || c == '_' -> i++
                // A decimal point, but not the range operators `..<` and `..=`, nor a method call.
                c == '.' && at(i + 1) != '.' && !isIdentStart(at(i + 1)) -> i++
                else -> break
            }
        }
        return token(T.NUMBER, i)
    }

    /** Scans a string body, including `\{ ... }` interpolations that may contain nested strings. */
    private fun string(from: Int): IElementType {
        var i = from
        var depth = 0
        var nestedQuote = false
        while (i < end && !isNewline(buffer[i])) {
            val c = buffer[i]
            when {
                c == '\\' && at(i + 1) == '{' && depth == 0 -> { depth = 1; i += 2 }
                c == '\\' && i + 1 < end && !isNewline(buffer[i + 1]) -> i += 2
                depth > 0 -> {
                    if (c == '"') nestedQuote = !nestedQuote
                    else if (!nestedQuote && c == '{') depth++
                    else if (!nestedQuote && c == '}') depth--
                    i++
                }
                c == '"' -> return token(T.STRING, i + 1)
                else -> i++
            }
        }
        return token(T.UNTERMINATED_STRING, i)
    }

    private fun char(from: Int): IElementType {
        var i = from
        while (i < end && !isNewline(buffer[i])) {
            when (buffer[i]) {
                '\\' -> i += if (i + 1 < end && !isNewline(buffer[i + 1])) 2 else 1
                '\'' -> return token(T.CHAR, i + 1)
                else -> i++
            }
        }
        return token(T.UNTERMINATED_CHAR, i)
    }

    private fun punctuation(c: Char, next: Char): IElementType = when (c) {
        '(' -> token(T.LPAREN, start + 1)
        ')' -> token(T.RPAREN, start + 1)
        '{' -> token(T.LBRACE, start + 1)
        '}' -> token(T.RBRACE, start + 1)
        '[' -> token(T.LBRACKET, start + 1)
        ']' -> token(T.RBRACKET, start + 1)
        ',' -> token(T.COMMA, start + 1)
        ';' -> token(T.SEMICOLON, start + 1)
        ':' -> if (next == ':') token(T.COLONCOLON, start + 2) else token(T.COLON, start + 1)
        '.' -> if (next == '.') {
            val third = at(start + 2)
            token(T.OPERATOR, start + if (third == '.' || third == '<' || third == '=') 3 else 2)
        } else token(T.DOT, start + 1)
        in OPERATOR_CHARS -> {
            var i = start + 1
            while (i < end && buffer[i] in OPERATOR_CHARS && !(buffer[i] == '/' && at(i + 1) == '/')) i++
            token(T.OPERATOR, i)
        }
        else -> token(TokenType.BAD_CHARACTER, start + 1)
    }

    private companion object {
        const val OPERATOR_CHARS = "+-*/%=<>!&|^~?"
    }
}
