package dev.moonbit.intellij

import com.intellij.psi.PsiErrorElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import dev.moonbit.intellij.lang.DeclarationKind
import dev.moonbit.intellij.lang.MoonBitDeclaration
import java.io.File

class MoonBitParserTest : BasePlatformTestCase() {
    private fun parse(text: String, name: String = "sample.mbt"): PsiFile = myFixture.configureByText(name, text)

    private fun errors(file: PsiFile) =
        PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).map { it.errorDescription }

    private fun assertClean(text: String, name: String = "sample.mbt") =
        assertEquals(text, emptyList<String>(), errors(parse(text, name)))

    private fun assertError(text: String, expected: String, name: String = "sample.mbt") {
        val found = errors(parse(text, name))
        assertTrue("expected \"$expected\" in $found for:\n$text", expected in found)
    }

    fun testValidDeclarations() {
        assertClean(
            """
            |///|
            |pub(all) struct Booking {
            |  id : Int
            |} derive(Eq, Show)
            |
            |///|
            |pub fn[T : Show] Array::render(self : Array[T]) -> String raise {
            |  let s = "a \{self.map(fn(x) { "<\{x}>" })} }"
            |  for i = 0; i < 3; i = i + 1 { println('}') }
            |  s
            |}
            |
            |fn main {
            |  let text =
            |    #| unbalanced ( [ {
            |    ${'$'}| also \{x}
            |  println(text)
            |}
            |
            |extern "wasm" fn abs(x : Int) -> Int =
            |  #|(func (param i32) (result i32))
            |
            |test "range" { for i in 0..<10 { ignore(1.0e-3 + 0xFF) } }
            |
            |impl Show for Booking with output(self, logger) {
            |  logger.write_string("booking")
            |}
            |
            |pub extend Booking with Show::{
            |  to_string,
            |}
            |
            |fn f(a : Array[Int]) -> Unit { a.extend([1]) }
            |
            |pub fn[T : Show] &Logger::write_object(self : &Logger, obj : T) -> Unit { obj.output(self) }
            |
            |async fn wait() -> Unit { () }
            |
            |pub fn q(x : Int) -> Int where {
            |  proof_ensure: result => result == x,
            |} {
            |  x
            |}
            """.trimMargin()
        )
    }

    fun testInterfaceFile() = assertClean(
        """
        |// Generated using `moon info`, DON'T EDIT IT
        |package "user/demo"
        |
        |// Values
        |pub const MAX : Int = 1
        |
        |pub fn book(Booking, Calendar) -> Outcome
        |
        |pub(all) enum Outcome {
        |  Accepted(Int)
        |}
        """.trimMargin(),
        "pkg.generated.mbti",
    )

    fun testConfigFile() {
        assertClean("import {\n  \"a/b\",\n}\n\noptions(\n  \"is-main\": true,\n)\n", "moon.pkg")
        assertError("import {\n  \"a/b\",\n", "'}' expected", "moon.pkg")
    }

    fun testStructuralErrors() {
        assertError("fn f() {\n  g(1\n}\n", "')' expected")
        assertError("fn f() {\n  1\n", "'}' expected")
        assertError("fn f() { [1, 2 }\n", "']' expected")
        assertError("fn f() { 1 } }\n", "Top-level declaration expected")
        assertError("println(1)\n", "Top-level declaration expected")
        assertError("fn () -> Int { 1 }\n", "Function name expected")
        assertError("struct lower { x : Int }\n", "Type name expected")
        assertError("fn f() { \"abc }\n", "Unterminated string literal")
        assertError("test \"t\"\n", "'{' expected after 'test'")
    }

    fun testUnclosedBraceDoesNotSwallowFollowingDeclarations() {
        val file = parse("fn a() {\n  1\n\n///|\npub fn b() { 2 }\n\nfn c() { 3 }\n")
        assertEquals(listOf("'}' expected"), errors(file))
        assertEquals(listOf("a", "b", "c"), declarations(file).map { it.name })
    }

    fun testDeclarationNamesAndKinds() {
        val file = parse("struct A {}\nfn A::len(self : A) -> Int { 0 }\nlet x = 1\nenum E { V }\n")
        assertEquals(
            listOf(
                "A" to DeclarationKind.STRUCT, "A::len" to DeclarationKind.FUNCTION,
                "x" to DeclarationKind.VALUE, "E" to DeclarationKind.ENUM,
            ),
            declarations(file).map { it.name to it.kind },
        )
    }

    private fun declarations(file: PsiFile) = file.children.filterIsInstance<MoonBitDeclaration>()

    /**
     * No false positives on real code: every file under the corpus roots must parse cleanly.
     * Pass roots with -PmoonbitCorpus=dir1:dir2
     */
    fun testRealSourcesParseWithoutErrors() {
        val roots = System.getProperty("moonbit.corpus").orEmpty().split(File.pathSeparator).filter { it.isNotBlank() }
        var count = 0
        val failures = mutableListOf<String>()
        for (root in roots) {
            File(root).walkTopDown()
                .onEnter { it.name != "_build" && it.name != ".mooncakes" }
                .filter { it.isFile && (it.extension in setOf("mbt", "mbtp", "mbti") || it.name in setOf("moon.pkg", "moon.mod")) }
                .forEach { source ->
                    count++
                    val name = if (source.name.startsWith("moon.")) source.name else "corpus.${source.extension}"
                    val file = parse(source.readText().replace("\r\n", "\n"), name)
                    PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).firstOrNull()?.let {
                        val line = file.text.take(it.textOffset).count { c -> c == '\n' } + 1
                        failures += "$source:$line ${it.errorDescription}"
                    }
                }
        }
        println("Corpus: $count files, ${failures.size} with errors")
        assertTrue("${failures.size} of $count files failed:\n" + failures.take(40).joinToString("\n"), failures.isEmpty())
    }
}
