package dev.moonbit.intellij.editor

import com.intellij.codeInsight.editorActions.smartEnter.SmartEnterProcessor
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiFile
import com.intellij.psi.tree.IElementType
import dev.moonbit.intellij.lang.MoonBitLexer
import dev.moonbit.intellij.lang.MoonBitTokenTypes as T

/**
 * Complete Current Statement. On the caret line it closes unclosed `(` and `[`, adds `{` after a block
 * header such as `if x`, opens an indented body (with a closing `}` unless the braces already balance),
 * and otherwise starts a new line. It works on tokens, so brackets in strings and comments are ignored.
 */
class MoonBitSmartEnterProcessor : SmartEnterProcessor() {
    private class Token(val type: IElementType, val start: Int, val end: Int)

    override fun process(project: Project, editor: Editor, psiFile: PsiFile): Boolean {
        val document = editor.document
        val text = document.charsSequence
        val line = document.getLineNumber(editor.caretModel.offset)
        val lineStart = document.getLineStartOffset(line)
        val lineEnd = document.getLineEndOffset(line)
        val tokens = lex(text)
        val code = tokens.filter { it.type != com.intellij.psi.TokenType.WHITE_SPACE && it.type !in T.COMMENTS }
        val onLine = code.filter { it.start in lineStart until lineEnd }
        val indent = text.substring(lineStart, lineEnd).takeWhile { it == ' ' || it == '\t' }
        val unit = INDENT

        val edit = if (onLine.isEmpty()) {
            Edit("", "\n$indent", indent.length)
        } else {
            plan(text, code, onLine, lineStart, lineEnd, indent, unit, psiFile.name.endsWith(".mbti"))
        }
        // The later offset goes first so the earlier one stays valid.
        val insertAt = onLine.lastOrNull()?.end ?: lineEnd
        document.insertString(lineEnd, edit.atEnd)
        document.insertString(insertAt, edit.atCode)
        editor.caretModel.moveToOffset(lineEnd + edit.atCode.length + 1 + edit.caretAfter)
        return true
    }

    /** [atCode] goes right after the last code token and [atEnd] at the end of the line. */
    private class Edit(val atCode: String, val atEnd: String, val caretAfter: Int)

    private fun plan(
        text: CharSequence, code: List<Token>, onLine: List<Token>, lineStart: Int, lineEnd: Int,
        indent: String, unit: String, interfaceFile: Boolean,
    ): Edit {
        val open = ArrayList<Char>()
        for (t in onLine) when (t.type) {
            T.LPAREN -> open += '('
            T.LBRACKET -> open += '['
            T.LBRACE -> open += '{'
            T.RPAREN -> if (open.lastOrNull() == '(') open.removeLast()
            T.RBRACKET -> if (open.lastOrNull() == '[') open.removeLast()
            T.RBRACE -> if (open.lastOrNull() == '{') open.removeLast()
        }
        // Stop at an open brace: a bracket below it belongs to an outer construct.
        val closers = StringBuilder()
        for (c in open.asReversed()) {
            if (c == '{') break
            closers.append(if (c == '(') ')' else ']')
        }
        val last = onLine.last()
        val endsWithBrace = closers.isEmpty() && last.type == T.LBRACE
        val bodyOwed = !endsWithBrace && isBlockHeader(text, code, onLine, last, lineStart, interfaceFile)

        if (!endsWithBrace && !bodyOwed) return Edit(closers.toString(), "\n$indent", indent.length)

        val opens = code.count { it.type == T.LBRACE }
        val closes = code.count { it.type == T.RBRACE }
        val needClose = bodyOwed || opens > closes
        val body = indent + unit
        val tail = "\n" + body + if (needClose) "\n$indent}" else ""
        return Edit(closers.toString() + if (bodyOwed) " {" else "", tail, body.length)
    }

    private fun isBlockHeader(
        text: CharSequence, code: List<Token>, onLine: List<Token>, last: Token, lineStart: Int, interfaceFile: Boolean,
    ): Boolean {
        if (last.type == T.COMMA || last.type == T.RBRACE) return false
        fun word(t: Token) = text.substring(t.start, t.end)
        val first = onLine.dropWhile { word(it) in MODIFIERS }.firstOrNull() ?: return false
        val keyword = word(first)
        if (keyword !in HEADERS) return false
        if (keyword == "fn" && (interfaceFile || enclosingOwner(text, code, lineStart) == "trait")) return false
        return true
    }

    /** The first word of the line holding the innermost unclosed `{` before [offset]. */
    private fun enclosingOwner(text: CharSequence, code: List<Token>, offset: Int): String? {
        val owners = ArrayList<String>()
        for (t in code) {
            if (t.start >= offset) break
            when (t.type) {
                T.LBRACE -> {
                    var from = t.start
                    while (from > 0 && text[from - 1] != '\n') from--
                    val first = code.firstOrNull { it.start >= from && it.start < t.start && text.substring(it.start, it.end) !in MODIFIERS }
                    owners += first?.let { text.substring(it.start, it.end) } ?: ""
                }
                T.RBRACE -> if (owners.isNotEmpty()) owners.removeLast()
            }
        }
        return owners.lastOrNull()
    }

    private fun lex(text: CharSequence): List<Token> {
        val lexer = MoonBitLexer()
        lexer.start(text)
        val out = ArrayList<Token>()
        while (true) {
            val type = lexer.tokenType ?: break
            out += Token(type, lexer.tokenStart, lexer.tokenEnd)
            lexer.advance()
        }
        return out
    }

    private companion object {
        /** What `moonfmt` uses, so Reformat Code leaves the result alone. */
        const val INDENT = "  "
        val MODIFIERS = setOf("pub", "priv", "async", "open")
        val HEADERS = setOf("if", "else", "while", "for", "loop", "match", "try", "test", "fn", "struct", "enum")
    }
}
