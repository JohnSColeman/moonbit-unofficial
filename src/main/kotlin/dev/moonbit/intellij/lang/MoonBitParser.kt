package dev.moonbit.intellij.lang

import com.intellij.lang.ASTNode
import com.intellij.lang.PsiBuilder
import com.intellij.lang.PsiParser
import com.intellij.psi.tree.IElementType
import dev.moonbit.intellij.lang.MoonBitElementTypes as E
import dev.moonbit.intellij.lang.MoonBitTokenTypes as T

/**
 * Structural parser: top-level declarations, their names, and nested bracket groups.
 *
 * It deliberately reports only errors that are certain whatever the expression grammar says
 * (unbalanced brackets, unterminated literals, malformed declaration headers, stray top-level
 * tokens). Full syntax and type checking comes from the MoonBit compiler through moon-lsp, which
 * stays correct as the language changes.
 */
class MoonBitParser : PsiParser {
    override fun parse(root: IElementType, builder: PsiBuilder): ASTNode {
        val file = builder.mark()
        parseInto(builder)
        file.done(root)
        return builder.treeBuilt
    }

    fun parseInto(builder: PsiBuilder) = Parsing(builder).file()

    fun parseGroups(builder: PsiBuilder) = Parsing(builder).groups()
}

private class Parsing(private val b: PsiBuilder) {
    fun file() {
        while (!b.eof()) {
            when {
                startsDeclaration() -> declaration()
                else -> stray()
            }
        }
    }

    fun groups() {
        while (!b.eof()) {
            if (isCloser(type)) errorToken("Unexpected '$text'") else element()
        }
    }

    private val type get() = b.tokenType
    private val text get() = b.tokenText.orEmpty()
    private fun isKeyword(vararg words: String) = type == T.KEYWORD && text in words

    private fun startsDeclaration() =
        type == T.ATTRIBUTE || (type == T.KEYWORD && text in DECLARATION_STARTERS) ||
            (atContextualStarter() && atColumnZero())

    /** Words such as `extend` that open a declaration but remain ordinary identifiers elsewhere. */
    private fun atContextualStarter() = type == T.LOWER_IDENT && text in CONTEXTUAL_STARTERS

    private fun atColumnZero(): Boolean {
        val offset = b.currentOffset
        return offset == 0 || b.originalText[offset - 1] == '\n'
    }

    /**
     * True at a keyword that can only open a new top-level declaration when written in column zero.
     * Used to stop an unclosed bracket from swallowing the rest of the file.
     */
    private fun atHardBoundary() =
        type == T.KEYWORD && text in HARD_BOUNDARIES && atColumnZero()

    /** Consumes tokens that do not belong to any declaration, reporting them once. */
    private fun stray() {
        if (type == T.SEMICOLON) {
            b.advanceLexer()
            return
        }
        val error = b.mark()
        do {
            if (isCloser(type)) b.advanceLexer() else element()
        } while (!b.eof() && !(startsDeclaration() && atColumnZero()))
        error.error("Top-level declaration expected")
    }

    private fun declaration() {
        val declaration = b.mark()
        modifiers()
        val kind = if (type == T.KEYWORD || atContextualStarter()) header() else null
        if (kind == null) {
            // Attributes with nothing to attach to, e.g. at the end of a file.
            declaration.done(E.OTHER)
            return
        }
        rest(kind)
        declaration.done(kind)
    }

    private fun modifiers() {
        while (!b.eof()) {
            when {
                type == T.ATTRIBUTE -> attribute()
                isKeyword("pub", "priv") -> {
                    b.advanceLexer()
                    if (type == T.LPAREN) element() // pub(all), pub(open), pub(readonly)
                }
                isKeyword("extern") -> {
                    b.advanceLexer()
                    if (type == T.STRING) b.advanceLexer()
                }
                isKeyword("async", "declare") -> b.advanceLexer()
                else -> return
            }
        }
    }

    /** An attribute runs to the end of its line, plus any bracketed arguments opened there. */
    private fun attribute() {
        b.advanceLexer()
        while (!b.eof() && !onNewLine()) element()
    }

    private fun onNewLine(): Boolean {
        var i = b.currentOffset - 1
        val source = b.originalText
        while (i >= 0 && source[i].isWhitespace()) {
            if (source[i] == '\n') return true
            i--
        }
        return false
    }

    /** Parses the keyword and name of a declaration and returns its element type. */
    private fun header(): IElementType {
        val keyword = text
        if (atContextualStarter()) b.remapCurrentToken(T.KEYWORD)
        b.advanceLexer()
        return when (keyword) {
            "fn", "predicate", "lemma" -> {
                functionName()
                if (keyword == "fn") E.FUNCTION else E.PREDICATE
            }
            "struct" -> typeName(E.STRUCT)
            "enum", "enumview", "extenum" -> typeName(E.ENUM)
            "trait" -> typeName(E.TRAIT)
            "suberror" -> typeName(E.ERROR_TYPE)
            "type" -> typeName(E.TYPE)
            "typealias", "fnalias", "traitalias", "using", "import" -> E.OTHER
            "let", "const" -> {
                if (isKeyword("mut")) b.advanceLexer()
                if (type == T.LOWER_IDENT || type == T.UPPER_IDENT) qualifiedName()
                else if (type != T.LPAREN && type != T.LBRACE && type != T.LBRACKET) b.error("Name expected")
                E.VALUE
            }
            "test" -> {
                if (type == T.STRING) name { b.advanceLexer() }
                E.TEST
            }
            "impl" -> {
                if (type == T.LBRACKET) element() // impl[T : Show] ...
                if (type == T.UPPER_IDENT || type == T.PACKAGE_REF) name { skipTypePath() }
                else b.error("Trait or type name expected")
                E.IMPL
            }
            else -> E.OTHER
        }
    }

    private fun functionName() {
        if (type == T.LBRACKET) element() // fn[T] name(...)
        if (type == T.OPERATOR && text == "&") b.advanceLexer() // &Trait::method on a trait object
        if (type == T.LOWER_IDENT || type == T.UPPER_IDENT || type == T.PACKAGE_REF) qualifiedName()
        else b.error("Function name expected")
    }

    private fun typeName(result: IElementType): IElementType {
        // `type! Name` is the older spelling of an error type.
        if (type == T.OPERATOR && text == "!") b.advanceLexer()
        if (type == T.LBRACKET) element() // type[T] Name
        if (type == T.UPPER_IDENT || type == T.PACKAGE_REF) qualifiedName()
        else b.error("Type name expected")
        return result
    }

    private inline fun name(consume: () -> Unit) {
        val marker = b.mark()
        consume()
        marker.done(E.NAME)
    }

    private fun qualifiedName() = name { skipTypePath() }

    /** `name`, `Type::name`, `@pkg.Type::name` */
    private fun skipTypePath() {
        b.advanceLexer()
        while ((type == T.COLONCOLON || type == T.DOT) && !b.eof()) {
            b.advanceLexer()
            if (type == T.LOWER_IDENT || type == T.UPPER_IDENT || type == T.KEYWORD) b.advanceLexer()
            else break
        }
    }

    /** Everything after the header, up to the next declaration. */
    private fun rest(kind: IElementType) {
        var hasBody = false
        while (!b.eof()) {
            // Column zero ends a declaration; indented keywords (`async` closures, local `fn`) do not.
            if (startsDeclaration() && atColumnZero()) break
            if (isCloser(type)) break // reported by stray()
            if (type == T.LBRACE) hasBody = true
            element()
        }
        if (kind == E.TEST && !hasBody) b.error("'{' expected after 'test'")
    }

    private fun isCloser(token: IElementType?) =
        token == T.RPAREN || token == T.RBRACE || token == T.RBRACKET

    /** One token, or a whole bracketed group. */
    private fun element() {
        when (type) {
            T.LBRACE -> group(T.RBRACE, "}", E.BRACE_BLOCK)
            T.LPAREN -> group(T.RPAREN, ")", E.PAREN_GROUP)
            T.LBRACKET -> group(T.RBRACKET, "]", E.BRACKET_GROUP)
            T.UNTERMINATED_STRING -> errorToken("Unterminated string literal")
            T.UNTERMINATED_CHAR -> errorToken("Unterminated character literal")
            com.intellij.psi.TokenType.BAD_CHARACTER -> errorToken("Unexpected character")
            else -> b.advanceLexer()
        }
    }

    private fun errorToken(message: String) {
        val marker = b.mark()
        b.advanceLexer()
        marker.error(message)
    }

    private val openClosers = ArrayList<IElementType>()

    private fun group(closer: IElementType, closerText: String, result: IElementType) {
        val marker = b.mark()
        b.advanceLexer()
        openClosers.add(closer)
        while (true) {
            if (b.eof() || atHardBoundary()) {
                b.error("'$closerText' expected")
                break
            }
            if (type == closer) {
                b.advanceLexer()
                break
            }
            if (isCloser(type)) {
                b.error("'$closerText' expected")
                // If an enclosing group wants this closer, leave it there; otherwise it is extra.
                if (type in openClosers) break
                b.advanceLexer()
                continue
            }
            element()
        }
        openClosers.removeAt(openClosers.lastIndex)
        marker.done(result)
    }

    private companion object {
        val CONTEXTUAL_STARTERS = setOf("extend")

        val HARD_BOUNDARIES = setOf("pub", "priv", "fn", "struct", "enum", "trait", "impl", "test", "suberror")

        val DECLARATION_STARTERS = HARD_BOUNDARIES + setOf(
            "type", "typealias", "fnalias", "traitalias", "let", "const", "extern", "async", "declare",
            "using", "import", "enumview", "extenum", "predicate", "lemma",
        )
    }
}
