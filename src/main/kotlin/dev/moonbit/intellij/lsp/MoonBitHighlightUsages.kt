package dev.moonbit.intellij.lsp

import com.intellij.codeInsight.highlighting.HighlightUsagesHandlerBase
import com.intellij.codeInsight.highlighting.HighlightUsagesHandlerFactory
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.util.TextRange
import com.intellij.platform.lsp.api.LspClient
import com.intellij.platform.lsp.api.LspClientManager
import com.intellij.platform.lsp.api.LspServerState
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.util.Consumer
import dev.moonbit.intellij.lang.MoonBitFile
import org.eclipse.lsp4j.Location
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.ReferenceContext
import org.eclipse.lsp4j.ReferenceParams
import dev.moonbit.intellij.lang.MoonBitTokenTypes as T

/**
 * Highlights the usages of the name under the caret.
 *
 * moon-lsp does not implement `textDocument/documentHighlight`, which the platform would use by
 * itself, but it does answer `textDocument/references` and respects scoping and shadowing. This
 * asks for references and keeps those in the current file.
 */
class MoonBitHighlightUsagesHandlerFactory : HighlightUsagesHandlerFactory, DumbAware {
    override fun createHighlightUsagesHandler(
        editor: Editor,
        file: PsiFile,
    ): HighlightUsagesHandlerBase<*>? {
        if (file !is MoonBitFile) return null
        val virtualFile = file.virtualFile ?: return null
        val client = LspClientManager.getInstance(file.project)
            .getClients(MoonBitLspIntegrationProvider::class.java)
            .firstOrNull { it.state == LspServerState.Running && it.descriptor.isSupportedFile(virtualFile) }
            ?: return null
        val target = identifierAt(file, editor.caretModel.offset) ?: return null
        return Handler(editor, file, client, target)
    }

    private class Handler(
        editor: Editor,
        file: PsiFile,
        private val client: LspClient,
        private val target: PsiElement,
    ) : HighlightUsagesHandlerBase<PsiElement>(editor, file) {
        override fun getTargets() = listOf(target)

        override fun selectTargets(
            targets: List<PsiElement>,
            selectionConsumer: Consumer<in List<PsiElement>>,
        ) = selectionConsumer.consume(targets)

        override fun computeUsages(targets: List<PsiElement>) {
            val virtualFile = myFile.virtualFile
            val document = myEditor.document
            val offset = target.textRange.startOffset
            val line = document.getLineNumber(offset)
            val position = Position(line, offset - document.getLineStartOffset(line))
            val documentId = client.getDocumentIdentifier(virtualFile)
            val params = ReferenceParams(documentId, position, ReferenceContext(true))

            val locations = client.sendRequestSync(TIMEOUT_MILLIS) { it.textDocumentService.references(params) }
                ?: return
            myReadUsages.addAll(rangesInDocument(locations, documentId.uri, document))
        }
    }

    companion object {
        private const val TIMEOUT_MILLIS = 2_000

        /** The identifier at the caret, including when the caret sits just after its last letter. */
        fun identifierAt(file: PsiFile, offset: Int): PsiElement? =
            sequenceOf(offset, offset - 1)
                .filter { it >= 0 }
                .mapNotNull(file::findElementAt)
                .firstOrNull { it.node.elementType == T.LOWER_IDENT || it.node.elementType == T.UPPER_IDENT }

        /**
         * Editor ranges for the locations that fall in the document at [uri]. Positions that no
         * longer fit the text, because it changed while the server was answering, are dropped.
         */
        fun rangesInDocument(locations: List<Location>, uri: String, document: Document): List<TextRange> =
            locations.filter { it.uri == uri }.mapNotNull { toTextRange(it.range, document) }.distinct()

        private fun toTextRange(range: Range, document: Document): TextRange? {
            fun offset(position: Position): Int? {
                if (position.line !in 0 until document.lineCount) return null
                val result = document.getLineStartOffset(position.line) + position.character
                return result.takeIf { position.character >= 0 && it <= document.getLineEndOffset(position.line) }
            }
            val start = offset(range.start) ?: return null
            val end = offset(range.end) ?: return null
            return if (start < end) TextRange(start, end) else null
        }
    }
}
