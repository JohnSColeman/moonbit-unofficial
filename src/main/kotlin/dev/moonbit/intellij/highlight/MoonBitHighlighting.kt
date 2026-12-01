package dev.moonbit.intellij.highlight

import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.Annotator
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.lexer.Lexer
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.editor.colors.TextAttributesKey.createTextAttributesKey
import com.intellij.openapi.fileTypes.SyntaxHighlighter
import com.intellij.openapi.fileTypes.SyntaxHighlighterBase
import com.intellij.openapi.fileTypes.SyntaxHighlighterFactory
import com.intellij.openapi.options.colors.AttributesDescriptor
import com.intellij.openapi.options.colors.ColorDescriptor
import com.intellij.openapi.options.colors.ColorSettingsPage
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import dev.moonbit.intellij.lang.DeclarationKind
import dev.moonbit.intellij.lang.MoonBitDeclaration
import dev.moonbit.intellij.lang.MoonBitElementTypes
import dev.moonbit.intellij.lang.MoonBitIcons
import dev.moonbit.intellij.lang.MoonBitLexer
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors as Defaults
import dev.moonbit.intellij.lang.MoonBitTokenTypes as T

object MoonBitColors {
    val KEYWORD = key("KEYWORD", Defaults.KEYWORD)
    val STRING = key("STRING", Defaults.STRING)
    val ESCAPE = key("ESCAPE", Defaults.VALID_STRING_ESCAPE)
    val NUMBER = key("NUMBER", Defaults.NUMBER)
    val LINE_COMMENT = key("LINE_COMMENT", Defaults.LINE_COMMENT)
    val DOC_COMMENT = key("DOC_COMMENT", Defaults.DOC_COMMENT)
    val TYPE_NAME = key("TYPE_NAME", Defaults.CLASS_NAME)
    val FUNCTION_DECLARATION = key("FUNCTION_DECLARATION", Defaults.FUNCTION_DECLARATION)
    val FUNCTION_CALL = key("FUNCTION_CALL", Defaults.FUNCTION_CALL)
    val PACKAGE = key("PACKAGE", Defaults.IDENTIFIER)
    val IDENTIFIER = key("IDENTIFIER", Defaults.IDENTIFIER)
    val ATTRIBUTE = key("ATTRIBUTE", Defaults.METADATA)
    val OPERATOR = key("OPERATOR", Defaults.OPERATION_SIGN)
    val BRACES = key("BRACES", Defaults.BRACES)
    val PARENTHESES = key("PARENTHESES", Defaults.PARENTHESES)
    val BRACKETS = key("BRACKETS", Defaults.BRACKETS)
    val COMMA = key("COMMA", Defaults.COMMA)
    val DOT = key("DOT", Defaults.DOT)
    val SEMICOLON = key("SEMICOLON", Defaults.SEMICOLON)
    val BAD_CHARACTER = key("BAD_CHARACTER", com.intellij.openapi.editor.HighlighterColors.BAD_CHARACTER)

    private fun key(name: String, fallback: TextAttributesKey) = createTextAttributesKey("MOONBIT_$name", fallback)
}

class MoonBitSyntaxHighlighter : SyntaxHighlighterBase() {
    override fun getHighlightingLexer(): Lexer = MoonBitLexer()

    override fun getTokenHighlights(tokenType: IElementType): Array<TextAttributesKey> = pack(
        when (tokenType) {
            T.KEYWORD -> MoonBitColors.KEYWORD
            T.STRING, T.UNTERMINATED_STRING, T.MULTILINE_STRING, T.CHAR, T.UNTERMINATED_CHAR -> MoonBitColors.STRING
            T.NUMBER -> MoonBitColors.NUMBER
            T.LINE_COMMENT -> MoonBitColors.LINE_COMMENT
            T.DOC_COMMENT -> MoonBitColors.DOC_COMMENT
            T.UPPER_IDENT -> MoonBitColors.TYPE_NAME
            T.LOWER_IDENT -> MoonBitColors.IDENTIFIER
            T.PACKAGE_REF -> MoonBitColors.PACKAGE
            T.ATTRIBUTE -> MoonBitColors.ATTRIBUTE
            T.OPERATOR -> MoonBitColors.OPERATOR
            T.LBRACE, T.RBRACE -> MoonBitColors.BRACES
            T.LPAREN, T.RPAREN -> MoonBitColors.PARENTHESES
            T.LBRACKET, T.RBRACKET -> MoonBitColors.BRACKETS
            T.COMMA -> MoonBitColors.COMMA
            T.DOT -> MoonBitColors.DOT
            T.SEMICOLON -> MoonBitColors.SEMICOLON
            TokenType.BAD_CHARACTER -> MoonBitColors.BAD_CHARACTER
            else -> null
        }
    )
}

class MoonBitSyntaxHighlighterFactory : SyntaxHighlighterFactory() {
    override fun getSyntaxHighlighter(project: Project?, virtualFile: VirtualFile?): SyntaxHighlighter =
        MoonBitSyntaxHighlighter()
}

private val ESCAPE_PATTERN = Regex("""\\(x[0-9a-fA-F]{2}|u\{[0-9a-fA-F]+}|u[0-9a-fA-F]{4}|o[0-7]{3}|[^{])""")

/** Highlighting that needs the syntax tree: function names and string escapes. Works without a server. */
class MoonBitAnnotator : Annotator {
    override fun annotate(element: PsiElement, holder: AnnotationHolder) {
        val type = element.node.elementType
        when {
            type == MoonBitElementTypes.NAME -> {
                val kind = (element.parent as? MoonBitDeclaration)?.kind
                if (kind == DeclarationKind.FUNCTION || kind == DeclarationKind.PREDICATE) {
                    paint(holder, element.textRange, MoonBitColors.FUNCTION_DECLARATION)
                }
            }
            type == T.STRING || type == T.CHAR -> ESCAPE_PATTERN.findAll(element.text).forEach {
                val start = element.textRange.startOffset + it.range.first
                paint(holder, TextRange(start, start + it.value.length), MoonBitColors.ESCAPE)
            }
        }
    }

    private fun paint(holder: AnnotationHolder, range: TextRange, key: TextAttributesKey) {
        holder.newSilentAnnotation(HighlightSeverity.INFORMATION).range(range).textAttributes(key).create()
    }
}

class MoonBitColorSettingsPage : ColorSettingsPage {
    override fun getDisplayName() = "MoonBit"
    override fun getIcon() = MoonBitIcons.FILE
    override fun getHighlighter(): SyntaxHighlighter = MoonBitSyntaxHighlighter()
    override fun getColorDescriptors(): Array<ColorDescriptor> = ColorDescriptor.EMPTY_ARRAY

    override fun getAttributeDescriptors(): Array<AttributesDescriptor> = listOf(
        "Keyword" to MoonBitColors.KEYWORD,
        "String" to MoonBitColors.STRING,
        "String escape" to MoonBitColors.ESCAPE,
        "Number" to MoonBitColors.NUMBER,
        "Comments//Line comment" to MoonBitColors.LINE_COMMENT,
        "Comments//Doc comment" to MoonBitColors.DOC_COMMENT,
        "Identifiers//Type name" to MoonBitColors.TYPE_NAME,
        "Identifiers//Function declaration" to MoonBitColors.FUNCTION_DECLARATION,
        "Identifiers//Function call (language server)" to MoonBitColors.FUNCTION_CALL,
        "Identifiers//Package reference" to MoonBitColors.PACKAGE,
        "Identifiers//Other" to MoonBitColors.IDENTIFIER,
        "Attribute" to MoonBitColors.ATTRIBUTE,
        "Operator" to MoonBitColors.OPERATOR,
        "Punctuation//Braces" to MoonBitColors.BRACES,
        "Punctuation//Parentheses" to MoonBitColors.PARENTHESES,
        "Punctuation//Brackets" to MoonBitColors.BRACKETS,
        "Punctuation//Comma" to MoonBitColors.COMMA,
        "Punctuation//Dot" to MoonBitColors.DOT,
        "Punctuation//Semicolon" to MoonBitColors.SEMICOLON,
        "Bad character" to MoonBitColors.BAD_CHARACTER,
    ).map { (name, key) -> AttributesDescriptor(name, key) }.toTypedArray()

    override fun getAdditionalHighlightingTagToDescriptorMap() = mapOf(
        "fn" to MoonBitColors.FUNCTION_DECLARATION,
        "call" to MoonBitColors.FUNCTION_CALL,
        "esc" to MoonBitColors.ESCAPE,
    )

    override fun getDemoText() = """
        ///|
        /// Greets everyone in the list.
        #deprecated
        pub fn <fn>greet_all</fn>(names : Array[String]) -> Unit raise {
          for name in names {
            <call>println</call>("Hello,<esc>\n</esc>\{name}") // trailing comment
          }
          let total : Int = @math.maximum(names.length(), 42);
        }
    """.trimIndent()
}
