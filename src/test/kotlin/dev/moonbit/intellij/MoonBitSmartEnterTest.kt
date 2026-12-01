package dev.moonbit.intellij

import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class MoonBitSmartEnterTest : BasePlatformTestCase() {
    private fun check(before: String, after: String, name: String = "a.mbt") {
        myFixture.configureByText(name, before)
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_COMPLETE_STATEMENT)
        myFixture.checkResult(after)
    }

    fun testClosesCallAndStartsNewLine() =
        check("fn f() {\n  println(\"a\"<caret>\n}\n", "fn f() {\n  println(\"a\")\n  <caret>\n}\n")

    fun testClosesNestedBracketsInOrder() =
        check("let x = f([1, g(2<caret>\n", "let x = f([1, g(2)])\n<caret>\n")

    fun testIgnoresBracketsInStringsAndComments() =
        check("let s = \"(\"<caret> // (\n", "let s = \"(\" // (\n<caret>\n")

    fun testAddsBlockToIfHeader() =
        check("fn f() {\n  if x > 1<caret>\n}\n", "fn f() {\n  if x > 1 {\n    <caret>\n  }\n}\n")

    fun testClosesParenAndAddsBlock() =
        check("while (a < b<caret>\n", "while (a < b) {\n  <caret>\n}\n")

    fun testBalancedOpenBraceOnlyGetsIndent() =
        check("fn f() {<caret>\n}\n", "fn f() {\n  <caret>\n}\n")

    fun testFunctionHeaderGetsBody() =
        check("fn f(x : Int) -> Int<caret>\n", "fn f(x : Int) -> Int {\n  <caret>\n}\n")

    fun testTraitMethodDeclarationIsLeftAlone() =
        check("trait T {\n  fn f(Self) -> Int<caret>\n}\n", "trait T {\n  fn f(Self) -> Int\n  <caret>\n}\n")

    fun testPlainStatementJustStartsNewLine() =
        check("fn f() {\n  let y = 1<caret>\n}\n", "fn f() {\n  let y = 1\n  <caret>\n}\n")
}
