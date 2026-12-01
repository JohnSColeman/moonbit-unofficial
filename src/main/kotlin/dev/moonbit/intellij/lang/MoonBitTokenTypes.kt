package dev.moonbit.intellij.lang

import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import com.intellij.psi.tree.TokenSet

class MoonBitTokenType(debugName: String) : IElementType(debugName, MoonBitLanguage) {
    override fun toString() = "MoonBit:" + super.toString()
}

object MoonBitTokenTypes {
    @JvmField val LINE_COMMENT = MoonBitTokenType("LINE_COMMENT")
    @JvmField val DOC_COMMENT = MoonBitTokenType("DOC_COMMENT")

    @JvmField val STRING = MoonBitTokenType("STRING")
    @JvmField val UNTERMINATED_STRING = MoonBitTokenType("UNTERMINATED_STRING")
    @JvmField val MULTILINE_STRING = MoonBitTokenType("MULTILINE_STRING")
    @JvmField val CHAR = MoonBitTokenType("CHAR")
    @JvmField val UNTERMINATED_CHAR = MoonBitTokenType("UNTERMINATED_CHAR")
    @JvmField val NUMBER = MoonBitTokenType("NUMBER")

    @JvmField val LOWER_IDENT = MoonBitTokenType("LOWER_IDENT")
    @JvmField val UPPER_IDENT = MoonBitTokenType("UPPER_IDENT")
    @JvmField val PACKAGE_REF = MoonBitTokenType("PACKAGE_REF")
    @JvmField val ATTRIBUTE = MoonBitTokenType("ATTRIBUTE")
    @JvmField val KEYWORD = MoonBitTokenType("KEYWORD")

    @JvmField val LPAREN = MoonBitTokenType("(")
    @JvmField val RPAREN = MoonBitTokenType(")")
    @JvmField val LBRACE = MoonBitTokenType("{")
    @JvmField val RBRACE = MoonBitTokenType("}")
    @JvmField val LBRACKET = MoonBitTokenType("[")
    @JvmField val RBRACKET = MoonBitTokenType("]")
    @JvmField val COMMA = MoonBitTokenType(",")
    @JvmField val DOT = MoonBitTokenType(".")
    @JvmField val SEMICOLON = MoonBitTokenType(";")
    @JvmField val COLON = MoonBitTokenType(":")
    @JvmField val COLONCOLON = MoonBitTokenType("::")
    @JvmField val OPERATOR = MoonBitTokenType("OPERATOR")

    @JvmField val COMMENTS = TokenSet.create(LINE_COMMENT, DOC_COMMENT)
    @JvmField val STRINGS = TokenSet.create(STRING, UNTERMINATED_STRING, MULTILINE_STRING, CHAR, UNTERMINATED_CHAR)
    @JvmField val WHITE_SPACES = TokenSet.create(TokenType.WHITE_SPACE)

    @JvmField
    val KEYWORDS: Set<String> = setOf(
        "as", "async", "assert", "break", "catch", "const", "continue", "declare", "defer", "derive",
        "else", "enum", "enumview", "extenum", "extern", "false", "fn", "fnalias", "for", "guard",
        "if", "impl", "import", "in", "is", "let", "letrec", "lexmatch", "loop", "match", "mut",
        "noraise", "nobreak", "priv", "pub", "raise", "readonly", "return", "struct", "suberror",
        "test", "throw", "trait", "traitalias", "true", "try", "type", "typealias", "using", "while",
        "with", "and",
        // Verification (.mbtp and `where` clauses)
        "predicate", "lemma", "where",
    )
}
