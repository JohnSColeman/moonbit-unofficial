package dev.moonbit.intellij.lang

import com.intellij.psi.tree.IElementType
import com.intellij.psi.tree.TokenSet

class MoonBitElementType(debugName: String) : IElementType(debugName, MoonBitLanguage)

enum class DeclarationKind(val label: String) {
    FUNCTION("function"), STRUCT("struct"), ENUM("enum"), TRAIT("trait"), IMPL("impl"),
    TYPE("type"), ERROR("suberror"), VALUE("value"), TEST("test"), PREDICATE("predicate"), OTHER("declaration"),
}

object MoonBitElementTypes {
    @JvmField val FUNCTION = MoonBitElementType("FUNCTION_DECLARATION")
    @JvmField val STRUCT = MoonBitElementType("STRUCT_DECLARATION")
    @JvmField val ENUM = MoonBitElementType("ENUM_DECLARATION")
    @JvmField val TRAIT = MoonBitElementType("TRAIT_DECLARATION")
    @JvmField val IMPL = MoonBitElementType("IMPL_DECLARATION")
    @JvmField val TYPE = MoonBitElementType("TYPE_DECLARATION")
    @JvmField val ERROR_TYPE = MoonBitElementType("SUBERROR_DECLARATION")
    @JvmField val VALUE = MoonBitElementType("VALUE_DECLARATION")
    @JvmField val TEST = MoonBitElementType("TEST_DECLARATION")
    @JvmField val PREDICATE = MoonBitElementType("PREDICATE_DECLARATION")
    @JvmField val OTHER = MoonBitElementType("OTHER_DECLARATION")

    @JvmField val NAME = MoonBitElementType("DECLARATION_NAME")

    @JvmField val BRACE_BLOCK = MoonBitElementType("BRACE_BLOCK")
    @JvmField val PAREN_GROUP = MoonBitElementType("PAREN_GROUP")
    @JvmField val BRACKET_GROUP = MoonBitElementType("BRACKET_GROUP")

    @JvmField
    val KINDS: Map<IElementType, DeclarationKind> = mapOf(
        FUNCTION to DeclarationKind.FUNCTION, STRUCT to DeclarationKind.STRUCT, ENUM to DeclarationKind.ENUM,
        TRAIT to DeclarationKind.TRAIT, IMPL to DeclarationKind.IMPL, TYPE to DeclarationKind.TYPE,
        ERROR_TYPE to DeclarationKind.ERROR, VALUE to DeclarationKind.VALUE, TEST to DeclarationKind.TEST,
        PREDICATE to DeclarationKind.PREDICATE, OTHER to DeclarationKind.OTHER,
    )

    @JvmField
    val DECLARATIONS: TokenSet = TokenSet.create(*KINDS.keys.toTypedArray())
}
