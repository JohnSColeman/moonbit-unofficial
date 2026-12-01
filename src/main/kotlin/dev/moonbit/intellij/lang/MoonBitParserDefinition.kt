package dev.moonbit.intellij.lang

import com.intellij.extapi.psi.ASTWrapperPsiElement
import com.intellij.extapi.psi.PsiFileBase
import com.intellij.lang.ASTNode
import com.intellij.lang.Language
import com.intellij.lang.ParserDefinition
import com.intellij.lang.PsiBuilder
import com.intellij.lang.PsiParser
import com.intellij.navigation.ItemPresentation
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.project.Project
import com.intellij.psi.FileViewProvider
import com.intellij.psi.PsiElement
import com.intellij.psi.tree.IFileElementType
import javax.swing.Icon

class MoonBitFile(viewProvider: FileViewProvider, language: Language, private val type: FileType) :
    PsiFileBase(viewProvider, language) {
    override fun getFileType() = type
}

/** A top-level declaration, as shown in the structure view and breadcrumbs. */
class MoonBitDeclaration(node: ASTNode) : ASTWrapperPsiElement(node) {
    val kind: DeclarationKind get() = MoonBitElementTypes.KINDS[node.elementType] ?: DeclarationKind.OTHER

    val nameElement: PsiElement? get() = node.findChildByType(MoonBitElementTypes.NAME)?.psi

    override fun getName(): String? = nameElement?.text

    override fun getTextOffset(): Int = nameElement?.textRange?.startOffset ?: super.getTextOffset()

    val displayName: String
        get() = name ?: if (kind == DeclarationKind.TEST) "test" else text.lineSequence().first().take(60)

    override fun getPresentation(): ItemPresentation = object : ItemPresentation {
        override fun getPresentableText() = displayName
        override fun getLocationString() = kind.label
        override fun getIcon(unused: Boolean): Icon = MoonBitIcons.FILE
    }
}

private object MoonBitFileElementTypes {
    val SOURCE = IFileElementType("MOONBIT_FILE", MoonBitLanguage)
    val INTERFACE = IFileElementType("MOONBIT_INTERFACE_FILE", MoonBitInterfaceLanguage)
    val CONFIG = IFileElementType("MOONBIT_CONFIG_FILE", MoonBitConfigLanguage)
}

abstract class MoonBitBaseParserDefinition(
    private val fileElementType: IFileElementType,
    private val fileType: FileType,
) : ParserDefinition {
    override fun createLexer(project: Project?) = MoonBitLexer()
    override fun createParser(project: Project?): PsiParser = MoonBitParser()
    override fun getFileNodeType() = fileElementType
    override fun getCommentTokens() = MoonBitTokenTypes.COMMENTS
    override fun getStringLiteralElements() = MoonBitTokenTypes.STRINGS

    override fun createElement(node: ASTNode): PsiElement =
        if (MoonBitElementTypes.DECLARATIONS.contains(node.elementType)) MoonBitDeclaration(node)
        else ASTWrapperPsiElement(node)

    override fun createFile(viewProvider: FileViewProvider) =
        MoonBitFile(viewProvider, fileElementType.language, fileType)
}

class MoonBitParserDefinition :
    MoonBitBaseParserDefinition(MoonBitFileElementTypes.SOURCE, MoonBitFileType)

class MoonBitInterfaceParserDefinition :
    MoonBitBaseParserDefinition(MoonBitFileElementTypes.INTERFACE, MoonBitInterfaceFileType) {
    override fun createParser(project: Project?) = PsiParser { root, builder: PsiBuilder ->
        // The leading `package "name"` line is specific to interface files.
        val file = builder.mark()
        if (builder.tokenText == "package") {
            builder.advanceLexer()
            if (builder.tokenType == MoonBitTokenTypes.STRING) builder.advanceLexer()
            else builder.error("Package name expected")
        }
        MoonBitParser().parseInto(builder)
        file.done(root)
        builder.treeBuilt
    }
}

/** Configuration files are not declaration-based, so only their bracket structure is checked. */
class MoonBitConfigParserDefinition :
    MoonBitBaseParserDefinition(MoonBitFileElementTypes.CONFIG, MoonBitConfigFileType) {
    override fun createParser(project: Project?) = PsiParser { root, builder: PsiBuilder ->
        val file = builder.mark()
        MoonBitParser().parseGroups(builder)
        file.done(root)
        builder.treeBuilt
    }
}
