package dev.marzahn.conventions.gradle.impact

import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class TestImpactTest {
    @get:Rule
    val dir = TemporaryFolder()

    private val sample by lazy { KotlinSample(dir.root) }

    @Test
    fun `a test reaches the classes it uses, directly or through others, in its module and its dependencies`() {
        sample.module(
            ":data",
            "Store.kt" to "package data\nclass Store { fun load() = Row() }",
            "Row.kt" to "package data\nclass Row",
            "Unused.kt" to "package data\nclass Unused",
        )
        sample.module(":unused", "Other.kt" to "package other\nclass Other")
        sample.module(
            ":app",
            "Screen.kt" to "package app\nimport data.Store\nclass Screen { fun show() = Store().load() }",
        )

        val impact = sample.impactOfTests(":app", testOf("app.Screen().show()"))

        assertEquals(
            mapOf("SampleTest.kt" to 0, "app/Screen.kt" to 1, "data/Row.kt" to 1, "data/Store.kt" to 2),
            impact.tests.single().distanceBySourceFile,
        )
        assertEquals(setOf(":app", ":data"), impact.tests.single().modules)
        assertEquals(
            setOf("SampleTest.kt", "app/Screen.kt", "data/Row.kt", "data/Store.kt", "data/Unused.kt", "other/Other.kt"),
            impact.sourceFiles,
        )
    }

    @Test
    fun `the distance is the shortest chain of classes`() {
        sample.module(
            ":app",
            "A.kt" to "class A { fun next() { B().next() } }",
            "B.kt" to "class B { fun next() { C().next() } }",
            "C.kt" to "class C { fun next() { D() } }",
            "D.kt" to "class D",
            "Shortcut.kt" to "class Shortcut { fun next() { C().next() } }",
        )

        val impact = sample.impactOfTests(":app", testOf("A().next(); Shortcut().next()"))

        assertEquals(
            mapOf("SampleTest.kt" to 0, "A.kt" to 1, "B.kt" to 2, "C.kt" to 2, "D.kt" to 3, "Shortcut.kt" to 1),
            impact.tests.single().distanceBySourceFile,
        )
    }

    @Test
    fun `a test reaches the file of an inline function, whatever its body leaves behind`() {
        sample.module(
            ":data",
            "Empty.kt" to "package data\ninline fun nothing() {}",
            "Value.kt" to "package data\ninline val seven: Int get() = 7",
            "Outer.kt" to "package data\ninline fun outer(block: () -> Unit) { inner(); block() }",
            "Inner.kt" to "package data\ninline fun inner() { println(Used()) }\nclass Used",
        )
        sample.module(":app", "Caller.kt" to "import data.*\nclass Caller { fun call() = outer { println(seven) } }")

        val impact = sample.impactOfTests(":app", testOf("data.nothing(); Caller().call()"))

        assertEquals(
            mapOf(
                "SampleTest.kt" to 0,
                "Caller.kt" to 1,
                "data/Empty.kt" to 1,
                "data/Value.kt" to 2,
                "data/Outer.kt" to 2,
                "data/Inner.kt" to 2,
            ),
            impact.tests.single().distanceBySourceFile,
        )
    }

    @Test
    fun `a test reaches the file of a const its classes use, though the compiler folded the value away`() {
        sample.module(
            ":data",
            "Limits.kt" to "package data\nobject Limits { const val LIMIT = 21; fun unused() = Unused() }",
            "Flags.kt" to "package data\nconst val ENABLED = false",
            "Doubled.kt" to "package data\nconst val DOUBLED = Limits.LIMIT * 2",
            "Player.kt" to """package data; class Player { companion object { const val NAME = "player" } }""",
            "Unused.kt" to "package data\nconst val UNUSED = 21\nclass Unused",
            "Private.kt" to "package hidden\nprivate const val DOUBLED = 21\nclass Private { val value = DOUBLED }",
        )
        sample.module(
            ":app",
            "Folded.kt" to "import data.DOUBLED as TWICE\nclass Folded { fun value() = TWICE + 1 }",
            "Branch.kt" to "import data.*\nclass Branch { fun value() = if (ENABLED) 1 else 2 }",
            "Text.kt" to """import data.Player; class Text { fun value() = "a ${'$'}{Player.NAME}" }""",
        )

        val impact = sample.impactOfTests(":app", testOf("Folded().value(); Branch().value(); Text().value()"))

        assertEquals(
            mapOf(
                "SampleTest.kt" to 0,
                "Folded.kt" to 1,
                "Branch.kt" to 1,
                "Text.kt" to 1,
                "data/Doubled.kt" to 2,
                "data/Flags.kt" to 2,
                "data/Player.kt" to 2,
                "data/Limits.kt" to 3,
            ),
            impact.tests.single().distanceBySourceFile,
        )
    }

    @Test
    fun `a test reaches the file of a const however its name and its user's package are written`() {
        sample.module(
            ":data",
            "Spaced.kt" to "package data\nconst val `MY LIMIT` = 3",
            "Annotated.kt" to """package data; const @Suppress("unused") val ANNOTATED = 4""",
        )
        sample.module(
            ":app",
            "SameLine.kt" to
                """@file:Suppress("package wrong") package app; class SameLine { val a = data.`MY LIMIT` }""",
            "Backticked.kt" to "package `app`\nclass Backticked { val a = data.ANNOTATED }",
        )

        val impact = sample.impactOfTests(":app", testOf("app.SameLine(); app.Backticked()"))

        assertEquals(
            mapOf(
                "SampleTest.kt" to 0,
                "app/SameLine.kt" to 1,
                "app/Backticked.kt" to 1,
                "data/Spaced.kt" to 2,
                "data/Annotated.kt" to 2,
            ),
            impact.tests.single().distanceBySourceFile,
        )
    }

    @Test
    fun `a comment hides neither the package nor the const it stands beside`() {
        sample.module(
            ":data",
            "Commented.kt" to
                """
                package data

                const
                /* the */
                val COMMENTED = 4
                """,
        )
        sample.module(
            ":app",
            "Header.kt" to
                """
                /* package notes here */
                // package more notes
                package app

                class Header { val a = data.COMMENTED }
                """,
        )

        val impact = sample.impactOfTests(":app", testOf("app.Header()"))

        assertEquals(
            mapOf("SampleTest.kt" to 0, "app/Header.kt" to 1, "data/Commented.kt" to 2),
            impact.tests.single().distanceBySourceFile,
        )
    }

    @Test
    fun `files with the same name and package in two source sets are both reached under that name`() {
        sample.module(
            ":app",
            "commonMain/Clock.kt" to "package app\nclass Clock { fun now() = Now() }\nclass Now",
            "jvmMain/Clock.kt" to "package app\nimport data.Zone\nclass SystemClock { fun zone() = 1 }",
            "jvmMain/Zone.kt" to "package data\nclass Zone",
        )

        val impact = sample.impactOfTests(
            ":app",
            "OneTest.kt" to testClass("OneTest", "app.Clock().now()"),
            "TwoTest.kt" to testClass("TwoTest", "app.SystemClock().zone()"),
        )

        assertEquals(
            listOf(mapOf("OneTest.kt" to 0, "app/Clock.kt" to 1), mapOf("TwoTest.kt" to 0, "app/Clock.kt" to 1)),
            impact.tests.map { it.distanceBySourceFile },
        )
    }

    @Test
    fun `every kind of class maps back to the file it was written in`() {
        sample.module(
            ":data",
            "Later.kt" to
                """
                package data

                inline fun later(crossinline block: () -> Unit): Runnable = object : Runnable {
                    override fun run() {
                        block()
                    }
                }
                """,
        )
        sample.module(
            ":app",
            "Several.kt" to "package app\nclass First\nclass Second { class Nested { inner class Deep } }",
            "functions.kt" to "package app\nfun topLevel() = listOf(1).map { it + 1 }",
            "Renamed.kt" to """@file:JvmName("Facade") @file:JvmMultifileClass package app; fun renamed() = 1""",
            "Lambdas.kt" to
                """
                package app

                import data.later

                enum class Mode { ON, OFF }

                class Lambdas {
                    val anonymous = object : Runnable { override fun run() = Unit }
                    val suspending: suspend () -> Unit = { }
                    val regenerated = later { println() }
                    fun name(mode: Mode) = when (mode) { Mode.ON -> 1; Mode.OFF -> 2 }
                }
                """,
        )

        val impact = sample.impactOfTests(
            ":app",
            testOf("app.Second.Nested().Deep(); app.topLevel(); app.renamed(); app.Lambdas()"),
        )

        val files = setOf(
            "SampleTest.kt",
            "app/Several.kt",
            "app/functions.kt",
            "app/Renamed.kt",
            "app/Lambdas.kt",
            "data/Later.kt",
        )
        assertEquals(files, impact.sourceFiles)
        assertEquals(files, impact.tests.single().distanceBySourceFile.keys)
    }

    @Test
    fun `a test reaches the value class that only a signature names`() {
        sample.module(
            ":app",
            "Id.kt" to "@JvmInline value class Id(val raw: String)",
            "Users.kt" to "class Users { fun length(id: Id) = id.raw.length }",
        )

        val impact = sample.impactOfTests(":app", testOf("println(Users::class.java)"))

        assertEquals(
            mapOf("SampleTest.kt" to 0, "Users.kt" to 1, "Id.kt" to 2),
            impact.tests.single().distanceBySourceFile,
        )
    }

    @Test
    fun `a class is listed when JUnit finds a test in it that is not heavy`() {
        sample.module(
            ":testing",
            "Heavy.kt" to "package dev.marzahn.conventions.testing\ninterface Heavy",
            "Contract.kt" to "abstract class Contract { @org.junit.Test fun holds() {} }",
            "Annotations.kt" to
                """
                import org.junit.jupiter.api.Tag
                import org.junit.jupiter.api.Test

                @Test annotation class FastTest
                @Tag("heavy") @Test annotation class HeavyTest
                """,
        )

        val impact = sample.impactOfTests(
            ":app",
            "Listed.kt" to
                """
                import org.junit.jupiter.api.Nested
                import org.junit.jupiter.api.Tag
                import org.junit.jupiter.api.Test

                class InheritedTest : Contract()
                class MetaAnnotatedTest { @FastTest fun runs() {} }
                class NestedTest { @Nested inner class Inner { @Test fun runs() {} } }
                class PartlyHeavyTest {
                    @Test fun runs() {}
                    @Tag("heavy") @Test fun heavy() {}
                }
                """,
            "Left.kt" to
                """
                import dev.marzahn.conventions.testing.Heavy
                import org.junit.experimental.categories.Category
                import org.junit.jupiter.api.Nested
                import org.junit.jupiter.api.Tag
                import org.junit.jupiter.api.Tags
                import org.junit.jupiter.api.Test

                class Helper { fun help() {} }
                abstract class Base { @Test fun runs() {} }
                @Category(Heavy::class) class CategoryTest { @org.junit.Test fun heavy() {} }
                @Tag("heavy") open class TaggedTest { @Test fun heavy() {} }
                class TaggedChildTest : TaggedTest() { @Test fun alsoHeavy() {} }
                @Tags(Tag("slow"), Tag("heavy")) class TagsTest { @Nested inner class Inner { @Test fun heavy() {} } }
                class HeavyMethodsTest { @HeavyTest fun heavy() {} }
                """,
        )

        assertEquals(
            listOf("InheritedTest", "MetaAnnotatedTest", "NestedTest", "PartlyHeavyTest"),
            impact.tests.map { it.testClass },
        )
    }

    @Test
    fun `only a heavy tag or category that JUnit applies to a test makes it heavy`() {
        val impact = sample.impactOfTests(
            ":app",
            "Listed.kt" to
                """
                import org.junit.jupiter.api.DisplayName
                import org.junit.jupiter.api.Tag
                import org.junit.jupiter.api.Test

                @DisplayName("heavy") class NamedHeavyTest { @DisplayName("heavy") @Test fun runs() {} }
                @Tag("heavy") class HeavyOuter {
                    @Test fun heavy() {}
                    class PlainNestedTest { @Test fun runs() {} }
                }
                """,
        )

        assertEquals(listOf("HeavyOuter", "NamedHeavyTest"), impact.tests.map { it.testClass })
    }

    @Test
    fun `a class is listed when its tests may come from a base class or a library`() {
        sample.library(
            "retrying",
            "Library.kt" to
                """
                package retrying

                @org.junit.jupiter.api.Test annotation class RetryingTest
                abstract class LibraryContract { @org.junit.jupiter.api.Test fun holds() {} }
                """,
        )

        val impact = sample.impactOfTests(
            ":app",
            "Listed.kt" to
                """
                import org.junit.jupiter.api.Nested
                import org.junit.jupiter.api.Test

                class JUnit3Test : junit.framework.TestCase() { fun testRuns() {} }
                class LibraryAnnotatedTest { @retrying.RetryingTest fun runs() {} }
                class LibraryBaseTest : retrying.LibraryContract()
                abstract class NestedContract { @Nested inner class Inner { @Test fun runs() {} } }
                class NestedContractTest : NestedContract()
                """,
            "Left.kt" to
                """
                import org.junit.jupiter.api.Nested
                import org.junit.jupiter.api.Tag
                import org.junit.jupiter.api.Test

                annotation class Marker
                class Helper : Runnable, () -> Unit {
                    @Marker @Deprecated("") override fun run() {}
                    override fun invoke() {}
                }
                @Tag("heavy") class HeavyBaseTest : retrying.LibraryContract()
                class HeavyNestedTest { @Tag("heavy") @Nested inner class Inner { @Test fun heavy() {} } }
                """,
        )

        assertEquals(
            listOf("JUnit3Test", "LibraryAnnotatedTest", "LibraryBaseTest", "NestedContract", "NestedContractTest"),
            impact.tests.map { it.testClass },
        )
    }

    @Test
    fun `a test uses Konsist when a class it reaches does`() {
        sample.module(":konsist", "Konsist.kt" to "package com.lemonappdev.konsist.api\nobject Konsist")
        sample.module(":testing", "Scope.kt" to "val scope = com.lemonappdev.konsist.api.Konsist")

        val impact = sample.impactOfTests(
            ":app",
            "ArchitectureTest.kt" to testClass("ArchitectureTest", "println(scope)"),
            "PlainTest.kt" to testClass("PlainTest", "println()"),
        )

        assertEquals(
            mapOf("ArchitectureTest" to true, "PlainTest" to false),
            impact.tests.associate { it.testClass to it.usesKonsist },
        )
    }

    @Test
    fun `the written file reads back as the same impact`() {
        sample.module(":data", "Store.kt" to "package data\nclass Store")
        val impact = sample.impactOfTests(
            ":app",
            "StoreTest.kt" to "package app\n" + testClass("StoreTest", "data.Store()"),
            "AloneTest.kt" to "package app\n" + testClass("AloneTest", "println()"),
        )
        val file = dir.newFile()

        impact.writeTo(file)

        assertEquals(listOf("app.AloneTest", "app.StoreTest"), impact.tests.map { it.testClass })
        assertEquals(impact, TestImpact.read(file))
    }

    private fun testOf(body: String): Pair<String, String> = "SampleTest.kt" to testClass("SampleTest", body)

    private fun testClass(name: String, body: String): String =
        "class $name { @org.junit.Test fun runs() { $body } }"
}
