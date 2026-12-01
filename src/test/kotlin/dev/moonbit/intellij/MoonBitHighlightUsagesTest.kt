package dev.moonbit.intellij

import com.intellij.openapi.util.TextRange
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import dev.moonbit.intellij.lsp.MoonBitHighlightUsagesHandlerFactory as Usages
import org.eclipse.lsp4j.Location
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range

class MoonBitHighlightUsagesTest : BasePlatformTestCase() {
    private fun location(uri: String, line: Int, from: Int, to: Int) =
        Location(uri, Range(Position(line, from), Position(line, to)))

    fun testKeepsOnlyValidRangesInThisFile() {
        myFixture.configureByText("a.mbt", "fn f(x : Int) -> Int {\n  x\n}\n")
        val ranges = Usages.rangesInDocument(
            listOf(
                location("file:///a.mbt", 0, 5, 6),
                location("file:///a.mbt", 1, 2, 3),
                location("file:///a.mbt", 1, 2, 3),
                location("file:///other.mbt", 1, 2, 3),
                location("file:///a.mbt", 1, 2, 40), // stale: past the end of the line
                location("file:///a.mbt", 99, 0, 1), // stale: past the end of the file
            ),
            "file:///a.mbt",
            myFixture.editor.document,
        )
        assertEquals(listOf(TextRange(5, 6), TextRange(25, 26)), ranges)
    }

    fun testFindsIdentifierAtAndJustAfterCaret() {
        val file = myFixture.configureByText("a.mbt", "fn f(abc : Int) { abc + 1 }\n")
        val start = file.text.indexOf("abc")
        assertEquals("abc", Usages.identifierAt(file, start)?.text)
        assertEquals("abc", Usages.identifierAt(file, start + 3)?.text)
        assertNull(Usages.identifierAt(file, file.text.indexOf("+")))
    }

    fun testNoHandlerWithoutARunningServer() {
        val file = myFixture.configureByText("a.mbt", "fn f(x : Int) { <caret>x }\n")
        assertNull(Usages().createHighlightUsagesHandler(myFixture.editor, file))
    }
}
