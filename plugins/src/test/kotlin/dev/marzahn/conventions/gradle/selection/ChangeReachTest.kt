package dev.marzahn.conventions.gradle.selection

import dev.marzahn.conventions.gradle.impact.ModuleSource
import dev.marzahn.conventions.gradle.impact.SourceFile
import dev.marzahn.conventions.gradle.impact.TestImpact
import dev.marzahn.conventions.gradle.impact.TestReach
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class ChangeReachTest {
    @get:Rule
    val dir = TemporaryFolder()

    private val build = BuildLayout(
        directoryByModule = mapOf(
            ":" to "",
            ":data" to "data",
            ":data:images" to "data/images",
            ":time" to "time",
            ":app" to "app",
        ),
        includedBuildDirectories = setOf("build-logic", "../shared-build"),
        deviceTestDirectories = setOf("app/src/androidTest/kotlin", "app/src/bothTests/kotlin", "data/onDevice"),
        otherSourceDirectories = setOf("app/src/test/kotlin", "app/src/bothTests/kotlin", "data/onDevice/shared"),
        copyPasteBaselines = setOf("data/config/cpd/baseline.txt", "gradle/cpd-baseline.txt"),
    )

    private val sources = mapOf(
        "data/src/main/kotlin/Store.kt" to "package data\nclass Store",
        "data/src/main/kotlin/Unused.kt" to "package data\nclass Unused",
        "data/src/main/kotlin/Aliases.kt" to "package data\ntypealias Name = String",
        "data/src/main/kotlin/Rows.kt" to "package data\nclass Rows\ntypealias Count = Int",
        "data/src/main/kotlin/Quotes.kt" to
            """
            package data

            class Quotes { val quote = '"'; val raw = ""${'"'}a""${'"'} }
            typealias `Quote Mark` = Char
            val last = ""${'"'}b""${'"'}
            """.trimIndent(),
        "data/src/main/kotlin/Mentions.kt" to
            """
            package data

            class Mentions {
                val text = "typealias Name = String"
                val raw = ""${'"'}
                    typealias Name = String
                ""${'"'}
                fun `typealias Name = String`() = 1
            }
            """.trimIndent(),
        "data/src/test/kotlin/StoreTest.kt" to "package data\nclass StoreTest",
        "data/images/src/main/java/Image.java" to "package images;\nclass Image {}",
        "time/src/commonMain/kotlin/Clock.kt" to
            "package time.clock\n// a typealias Now would do\ninternal expect suspend fun now(): Long",
        "time/src/jvmMain/kotlin/Clock.jvm.kt" to "package time.clock\ninternal actual suspend fun now() = 1L",
        "time/src/iosMain/kotlin/Clock.ios.kt" to "package time.clock\ninternal actual suspend fun now() = 2L",
        "time/src/commonMain/kotlin/Tick.kt" to "package time.clock\nexpect fun tick(): Tick\ntypealias Tick = Long",
        "time/src/commonMain/kotlin/Zone.kt" to "package time.zone\nexpect class Zone\nclass Rules",
        "time/src/jvmMain/kotlin/Zone.jvm.kt" to "package time.zone\nactual class Zone",
        "time/src/commonMain/kotlin/Day.kt" to "package time.day\nexpect class Day",
        "time/src/jvmMain/kotlin/Day.jvm.kt" to "package time.day\nactual typealias Day = java.time.LocalDate",
        "app/src/main/kotlin/Screen.kt" to "package app\nclass Screen",
        "app/src/jvmMain/kotlin/Wake.jvm.kt" to "package time.clock\nactual fun wake() = 1",
        "app/src/test/kotlin/AloneTest.kt" to "package app\nclass AloneTest",
        "app/src/test/kotlin/ArchitectureTest.kt" to "package app\nclass ArchitectureTest",
        "app/src/androidTest/kotlin/ScreenDeviceTest.kt" to "package app\nclass ScreenDeviceTest\ntypealias Id = Int",
        "app/src/androidTest/kotlin/FakeScreen.kt" to "package app\nclass FakeScreen",
        "app/src/bothTests/kotlin/Names.kt" to "package app\ntypealias Names = List<String>",
        "data/onDevice/StoreDevice.java" to "package data;\nclass StoreDevice {}",
        "data/onDevice/shared/Rows.java" to "package data;\nclass SharedRows {}",
    )

    private val tests = listOf(
        test("StoreTest", setOf(":data"), "data/StoreTest.kt", "data/Store.kt"),
        test(
            "ScreenTest",
            setOf(":app", ":data"),
            "app/ScreenTest.kt",
            "app/Screen.kt",
            "app/FakeScreen.kt",
            "data/Store.kt",
        ),
        test("ImageTest", setOf(":app", ":data:images"), "app/ImageTest.kt", "images/Image.java"),
        test("ClockTest", setOf(":time"), "time/ClockTest.kt", "time/clock/Clock.jvm.kt"),
        test("ZoneTest", setOf(":time"), "time/ZoneTest.kt", "time/zone/Zone.jvm.kt"),
        test("RulesTest", setOf(":time"), "time/RulesTest.kt", "time/zone/Zone.kt"),
        test("WakeTest", setOf(":app"), "app/WakeTest.kt", "time/clock/Wake.jvm.kt", "data/Aliases.kt"),
        test("AloneTest", setOf(":app"), "app/AloneTest.kt"),
        test("ArchitectureTest", setOf(":app"), "app/ArchitectureTest.kt").copy(usesKonsist = true),
    )

    private val compiledSources = setOf(
        ModuleSource(":data", "data/Store.kt"),
        ModuleSource(":data", "data/Unused.kt"),
        ModuleSource(":data", "data/Rows.kt"),
        ModuleSource(":data", "data/Quotes.kt"),
        ModuleSource(":data", "data/Mentions.kt"),
        ModuleSource(":data", "data/StoreTest.kt"),
        ModuleSource(":data:images", "images/Image.java"),
        ModuleSource(":time", "time/clock/Clock.jvm.kt"),
        ModuleSource(":time", "time/zone/Zone.kt"),
        ModuleSource(":time", "time/zone/Zone.jvm.kt"),
        ModuleSource(":app", "app/Screen.kt"),
        ModuleSource(":app", "app/FakeScreen.kt"),
        ModuleSource(":app", "data/Aliases.kt"),
        ModuleSource(":app", "time/clock/Wake.jvm.kt"),
        ModuleSource(":app", "app/AloneTest.kt"),
        ModuleSource(":app", "app/ArchitectureTest.kt"),
    )

    private fun test(name: String, modules: Set<String>, vararg sourceFiles: String) = TestReach(
        testClass = name,
        distanceBySourceFile = sourceFiles.associateWith { 1 },
        modules = modules,
        usesKonsist = false,
        holdsFastTests = true,
    )

    private fun testsSelectedBy(vararg changedPaths: String): Set<String> {
        val sourceByPath = sources.mapValues { (path, text) ->
            val file = dir.root.resolve(path)
            file.parentFile.mkdirs()
            file.writeText(text)
            SourceFile.read(file)
        }
        val reaches = ChangeReach(
            build = build,
            sources = SourceIndex.of(sourceByPath),
            compiledSources = compiledSources,
        ).of(changedPaths.toList())
        return TestImpact(compiledSources, tests).testsCoveredBy(reaches).mapTo(mutableSetOf()) { it.testClass }
    }

    @Test
    fun `a changed source runs the tests that reach it, and a Kotlin one the tests that use Konsist`() {
        assertEquals(
            setOf("StoreTest", "ScreenTest", "ArchitectureTest"),
            testsSelectedBy("data/src/main/kotlin/Store.kt"),
        )
        assertEquals(setOf("ArchitectureTest"), testsSelectedBy("data/src/main/kotlin/Unused.kt"))
        assertEquals(setOf("ImageTest"), testsSelectedBy("data/images/src/main/java/Image.java"))
        assertEquals(emptySet(), testsSelectedBy())
    }

    @Test
    fun `a changed test class runs, and no test of a module that depends on its module`() {
        assertEquals(setOf("AloneTest", "ArchitectureTest"), testsSelectedBy("app/src/test/kotlin/AloneTest.kt"))
        assertEquals(setOf("StoreTest", "ArchitectureTest"), testsSelectedBy("data/src/test/kotlin/StoreTest.kt"))
    }

    @Test
    fun `a file that configures the build runs every test`() {
        val everyTest = tests.mapTo(mutableSetOf()) { it.testClass }
        listOf(
            "settings.gradle.kts",
            "data/build.gradle.kts",
            "app/legacy.gradle",
            "gradle.properties",
            "gradle/libs.versions.toml",
            "versions/shared.versions.toml",
            "gradle/wrapper/gradle-wrapper.properties",
            "gradlew",
            "buildSrc/src/main/kotlin/Tasks.kt",
            "build-logic/src/main/kotlin/Plugin.kt",
            "../shared-build/src/main/resources/defaults.yml",
        ).forEach { path -> assertEquals(everyTest, testsSelectedBy(path), path) }
    }

    @Test
    fun `a file that is not code runs every test that reaches the innermost module holding it`() {
        assertEquals(setOf("StoreTest", "ScreenTest"), testsSelectedBy("data/src/main/resources/rows.json"))
        assertEquals(setOf("ImageTest"), testsSelectedBy("data/images/logo.png"))
        assertEquals(emptySet(), testsSelectedBy("README.md", "../web/index.ts", "database/schema.sql"))
    }

    @Test
    fun `a source only device tests compile runs no test of its module, deleted or not`() {
        assertEquals(setOf("ArchitectureTest"), testsSelectedBy("app/src/androidTest/kotlin/ScreenDeviceTest.kt"))
        assertEquals(setOf("ArchitectureTest"), testsSelectedBy("app/src/androidTest/kotlin/Deleted.kt"))
        assertEquals(emptySet(), testsSelectedBy("data/onDevice/StoreDevice.java"))
    }

    @Test
    fun `a source in a device test directory still runs the fast tests that reach its classes`() {
        assertEquals(
            setOf("ScreenTest", "ArchitectureTest"),
            testsSelectedBy("app/src/androidTest/kotlin/FakeScreen.kt"),
        )
    }

    @Test
    fun `a source that device tests share, and a file of theirs that is not code, run the tests of the module`() {
        val reachApp = setOf("ScreenTest", "ImageTest", "WakeTest", "AloneTest", "ArchitectureTest")

        assertEquals(reachApp, testsSelectedBy("app/src/bothTests/kotlin/Names.kt"))
        assertEquals(reachApp, testsSelectedBy("app/src/bothTests/kotlin/Deleted.kt"))
        assertEquals(reachApp, testsSelectedBy("app/src/androidTest/kotlin/screens.json"))
        assertEquals(setOf("StoreTest", "ScreenTest"), testsSelectedBy("data/onDevice/shared/Rows.java"))
    }

    @Test
    fun `a baseline of the copy-paste check runs no test, wherever the build keeps it`() {
        assertEquals(emptySet(), testsSelectedBy("data/config/cpd/baseline.txt", "gradle/cpd-baseline.txt"))
        assertEquals(setOf("StoreTest", "ScreenTest"), testsSelectedBy("data/config/cpd/other.txt"))
    }

    @Test
    fun `a source with a declaration that leaves no class runs every test that reaches its module`() {
        val reachData = setOf("StoreTest", "ScreenTest", "ArchitectureTest")

        assertEquals(reachData, testsSelectedBy("data/src/main/kotlin/Aliases.kt"))
        assertEquals(reachData, testsSelectedBy("data/src/main/kotlin/Rows.kt"))
        assertEquals(reachData, testsSelectedBy("data/src/main/kotlin/Quotes.kt"))
        assertEquals(reachData, testsSelectedBy("data/src/main/kotlin/Deleted.kt"))
    }

    @Test
    fun `a source that only mentions a typealias runs no more than the tests that reach it`() {
        assertEquals(setOf("ArchitectureTest"), testsSelectedBy("data/src/main/kotlin/Mentions.kt"))
    }

    @Test
    fun `an expect file runs the tests that reach its actuals, and those that reach its own classes`() {
        assertEquals(setOf("ClockTest", "ArchitectureTest"), testsSelectedBy("time/src/commonMain/kotlin/Clock.kt"))
        assertEquals(
            setOf("ZoneTest", "RulesTest", "ArchitectureTest"),
            testsSelectedBy("time/src/commonMain/kotlin/Zone.kt"),
        )
    }

    @Test
    fun `an expect file runs every test that reaches its module when it or its actual declares a typealias`() {
        val reachTime = setOf("ClockTest", "ZoneTest", "RulesTest", "ArchitectureTest")

        assertEquals(reachTime, testsSelectedBy("time/src/commonMain/kotlin/Day.kt"))
        assertEquals(reachTime, testsSelectedBy("time/src/commonMain/kotlin/Tick.kt"))
    }
}
