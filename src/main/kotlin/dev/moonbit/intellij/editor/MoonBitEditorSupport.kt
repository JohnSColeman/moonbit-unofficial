package dev.moonbit.intellij.editor

import com.intellij.codeInsight.editorActions.SimpleTokenSetQuoteHandler
import com.intellij.ide.structureView.StructureViewModel
import com.intellij.ide.structureView.StructureViewModelBase
import com.intellij.ide.structureView.StructureViewTreeElement
import com.intellij.ide.structureView.TreeBasedStructureViewBuilder
import com.intellij.ide.util.treeView.smartTree.Sorter
import com.intellij.ide.util.treeView.smartTree.TreeElement
import com.intellij.lang.ASTNode
import com.intellij.lang.BracePair
import com.intellij.lang.Commenter
import com.intellij.lang.PairedBraceMatcher
import com.intellij.lang.PsiStructureViewFactory
import com.intellij.lang.folding.FoldingBuilderEx
import com.intellij.lang.folding.FoldingDescriptor
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.SyntaxTraverser
import com.intellij.psi.tree.IElementType
import dev.moonbit.intellij.lang.MoonBitDeclaration
import dev.moonbit.intellij.lang.MoonBitElementTypes
import dev.moonbit.intellij.lang.MoonBitTokenTypes as T

class MoonBitBraceMatcher : PairedBraceMatcher {
    override fun getPairs() = arrayOf(
        BracePair(T.LBRACE, T.RBRACE, true),
        BracePair(T.LPAREN, T.RPAREN, false),
        BracePair(T.LBRACKET, T.RBRACKET, false),
    )

    override fun isPairedBracesAllowedBeforeType(lbraceType: IElementType, contextType: IElementType?) = true
    override fun getCodeConstructStart(file: PsiFile, openingBraceOffset: Int) = openingBraceOffset
}

class MoonBitQuoteHandler :
    SimpleTokenSetQuoteHandler(T.STRING, T.UNTERMINATED_STRING, T.CHAR, T.UNTERMINATED_CHAR)

/** MoonBit has line comments only. */
class MoonBitCommenter : Commenter {
    override fun getLineCommentPrefix() = "//"
    override fun getBlockCommentPrefix(): String? = null
    override fun getBlockCommentSuffix(): String? = null
    override fun getCommentedBlockCommentPrefix(): String? = null
    override fun getCommentedBlockCommentSuffix(): String? = null
}

class MoonBitFoldingBuilder : FoldingBuilderEx(), DumbAware {
    override fun buildFoldRegions(root: PsiElement, document: Document, quick: Boolean): Array<FoldingDescriptor> =
        SyntaxTraverser.psiTraverser(root)
            .filter { it.node.elementType == MoonBitElementTypes.BRACE_BLOCK }
            .filter { spansLines(it.textRange, document) }
            .toList()
            .map { FoldingDescriptor(it.node, it.textRange) }
            .toTypedArray()

    private fun spansLines(range: TextRange, document: Document) =
        range.length > 2 && document.getLineNumber(range.startOffset) < document.getLineNumber(range.endOffset)

    override fun getPlaceholderText(node: ASTNode) = "{...}"
    override fun isCollapsedByDefault(node: ASTNode) = false
}

class MoonBitStructureViewFactory : PsiStructureViewFactory {
    override fun getStructureViewBuilder(psiFile: PsiFile) = object : TreeBasedStructureViewBuilder() {
        override fun createStructureViewModel(editor: Editor?): StructureViewModel =
            StructureViewModelBase(psiFile, editor, StructureElement(psiFile))
                .withSorters(Sorter.ALPHA_SORTER)
                .withSuitableClasses(MoonBitDeclaration::class.java)
    }
}

private class StructureElement(private val element: PsiElement) : StructureViewTreeElement {
    override fun getValue() = element

    override fun getPresentation() =
        (element as? MoonBitDeclaration)?.presentation
            ?: (element as PsiFile).presentation!!

    override fun getChildren(): Array<TreeElement> =
        if (element is PsiFile) {
            element.children.filterIsInstance<MoonBitDeclaration>()
                .map { StructureElement(it) }
                .toTypedArray()
        } else emptyArray()

    override fun navigate(requestFocus: Boolean) {
        (element as? com.intellij.pom.Navigatable)?.navigate(requestFocus)
    }

    override fun canNavigate() = (element as? com.intellij.pom.Navigatable)?.canNavigate() == true
    override fun canNavigateToSource() = canNavigate()
}
