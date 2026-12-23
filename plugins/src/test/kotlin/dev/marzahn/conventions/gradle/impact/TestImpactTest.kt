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
            impact.testClasses.single().distanceBySourceFile,
        )
        assertEquals(setOf(":app", ":data"), impact.testClasses.single().modules)
        assertEquals(
            setOf(
                ModuleSource(":app", "SampleTest.kt"),
                ModuleSource(":app", "app/Screen.kt"),
                ModuleSource(":data", "data/Row.kt"),
                ModuleSource(":data", "data/Store.kt"),
                ModuleSource(":data", "data/Unused.kt"),
                ModuleSource(":unused", "other/Other.kt"),
            ),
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
            impact.testClasses.single().distanceBySourceFile,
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
            impact.testClasses.single().distanceBySourceFile,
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
            impact.testClasses.single().distanceBySourceFile,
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
            impact.testClasses.single().distanceBySourceFile,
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
            impact.testClasses.single().distanceBySourceFile,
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
            impact.testClasses.map { it.distanceBySourceFile },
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
        assertEquals(files, impact.sourceFiles.mapTo(mutableSetOf()) { it.name })
        assertEquals(files, impact.testClasses.single().distanceBySourceFile.keys)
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
            impact.testClasses.single().distanceBySourceFile,
        )
    }

    @Test
    fun `a class that shows no test is listed with all that it and its nested classes reach`() {
        sample.module(
            ":data",
            "Store.kt" to "package data\nclass Store",
            "Row.kt" to "package data\nclass Row",
        )

        val impact = sample.impactOfTests(
            ":app",
            "Rules.kt" to "class Rules { val store = data.Store(); class Nested { val row = data.Row() } }",
        )

        assertEquals(
            listOf(
                TestReach(
                    testClass = "Rules",
                    distanceBySourceFile = mapOf("Rules.kt" to 0, "data/Store.kt" to 1, "data/Row.kt" to 1),
                    modules = setOf(":app", ":data"),
                    usesKonsist = false,
                    holdsFastTests = false,
                ),
            ),
            impact.testClasses,
        )
    }

    private fun classesHoldingFastTests(source: String): Set<String> {
        sample.module(
            ":testing",
            "Contracts.kt" to
                """
                package sample

                import org.junit.jupiter.api.*

                interface Heavy
                @Tag("heavy") @Test annotation class HeavyTest
                @Test annotation class PlainTest
                abstract class Contract { @Test fun inherited() = Unit }
                @Tag("heavy") abstract class HeavyContract { @Test fun inherited() = Unit }
                abstract class NestedContract { @Nested inner class Case { @Test fun inherited() = Unit } }
                """,
        )

        val imports = listOf("org.junit.experimental.categories.Category", "org.junit.jupiter.api.*", "sample.*")
            .joinToString("") { "import $it\n" }
        val impact = sample.impactOfTests(":app", "Tests.kt" to imports + source.trimIndent())
        return impact.testClasses.filter { it.holdsFastTests }.mapTo(mutableSetOf()) { it.testClass }
    }

    @Test
    fun `a class holds fast tests when a test it declares or inherits has no excluded tag`() {
        val fast = classesHoldingFastTests(
            """
            class Junit4 { @org.junit.Test fun runs() = Unit }
            class Junit4Theory { @org.junit.experimental.theories.Theory fun runs() = Unit }
            class Junit5 { @Test fun runs() = Unit }
            class Mixed { @Test fun runs() = Unit; @Test @Tag("heavy") fun slow() = Unit }
            class InNested { @Nested inner class Case { @Test fun runs() = Unit } }
            class Composed { @PlainTest fun runs() = Unit }
            class Inheriting : Contract()
            class InheritingNested : NestedContract()
            class Junit3 : junit.framework.TestCase() { fun testRuns() = Unit }
            class Repeated { @RepeatedTest(2) fun runs() = Unit }
            class Factory { @TestFactory fun runs() = emptyList<DynamicTest>() }
            class NamedLikeATag { @Test @DisplayName("heavy") fun runs() = Unit }
            @Tag("heavy") class InStaticClass { class Case { @Test fun runs() = Unit } }
            """,
        )

        assertEquals(
            setOf(
                "Junit4",
                "Junit4Theory",
                "Junit5",
                "Mixed",
                "InNested",
                "Composed",
                "Inheriting",
                "InheritingNested",
                "Junit3",
                "Repeated",
                "Factory",
                "NamedLikeATag",
                "InStaticClass",
            ),
            fast,
        )
    }

    @Test
    fun `a class with no test, or whose tests all have an excluded tag, holds no fast tests`() {
        val fast = classesHoldingFastTests(
            """
            class Helper(val name: String)
            class Junit3Helper { fun testRuns() = Unit }
            abstract class Base { @Test fun runs() = Unit }
            abstract class NestedBase { @Nested inner class Case { @Test fun runs() = Unit } }
            class HeavyMethod { @Test @Tag("heavy") fun slow() = Unit }
            class HeavyWithSetup { @BeforeEach fun setUp() = Unit; @Test @Tag("heavy") fun slow() = Unit }
            class HeavyWithRule {
                @get:org.junit.Rule val dir = org.junit.rules.TemporaryFolder()
                @org.junit.Test @Category(Heavy::class) fun slow() = Unit
            }
            class HeavyComposed { @HeavyTest fun slow() = Unit }
            class HeavyInherited : HeavyContract()
            @Category(Heavy::class) class HeavyCategory { @org.junit.Test fun slow() = Unit }
            @Tag("heavy") class HeavyNested { @Nested inner class Case { @Test fun slow() = Unit } }
            @Tag("heavy") class HeavyInheritingNested : NestedContract()
            @Tags(Tag("other"), Tag("heavy")) class HeavyAmongTags { @Test fun slow() = Unit }
            """,
        )

        assertEquals(emptySet(), fast)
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
            impact.testClasses.associate { it.testClass to it.usesKonsist },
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

        assertEquals(listOf("app.AloneTest", "app.StoreTest"), impact.testClasses.map { it.testClass })
        assertEquals(impact, TestImpact.read(file))
    }

    private fun testOf(body: String): Pair<String, String> = "SampleTest.kt" to testClass("SampleTest", body)

    private fun testClass(name: String, body: String): String =
        "class $name { @org.junit.Test fun runs() { $body } }"
}
