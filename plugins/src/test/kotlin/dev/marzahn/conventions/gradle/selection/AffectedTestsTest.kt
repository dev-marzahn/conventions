package dev.marzahn.conventions.gradle.selection

import dev.marzahn.conventions.gradle.SampleBuild
import dev.marzahn.conventions.gradle.SampleRepository
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.rules.TemporaryFolder

private const val STORE = "data/src/main/kotlin/Store.kt"
private const val SCREEN = "app/src/main/kotlin/Screen.kt"

class AffectedTestsTest {
    @get:Rule
    val dir = TemporaryFolder()

    private val repository by lazy { SampleRepository(dir.root) }

    private fun SampleBuild.testsRunIn(vararg modules: String): Map<String, Set<String>> =
        modules.associateWith { testsRunBy("affectedTest", it) }

    private fun SampleBuild.writeTest(path: String, name: String, body: String, annotation: String = "") {
        val method = name.replaceFirstChar(Char::lowercase)
        write(path, "class $name { $annotation @org.junit.jupiter.api.Test fun $method() { $body } }")
    }

    private fun twoModules(): SampleBuild =
        SampleBuild(dir.root, "conventions.affected-check", "").apply {
            include(":data", ":app")
            write("config/detekt/detekt.yml", "style:\n  FunctionOnlyReturningConstant:\n    active: false")
            write("data/build.gradle.kts", """plugins { id("conventions.kotlin-jvm") }""")
            write(
                "app/build.gradle.kts",
                """
                plugins { id("conventions.kotlin-jvm") }

                dependencies { implementation(project(":data")) }
                """,
            )
            write(STORE, "class Store { fun rows() = 1 }")
            write("data/src/main/kotlin/Limit.kt", "const val LIMIT = 21")
            writeTest("data/src/test/kotlin/StoreTest.kt", "StoreTest", "check(Store().rows() > 0)")
            writeTest("data/src/test/kotlin/OtherTest.kt", "OtherTest", "")
            writeTest(
                "data/src/test/kotlin/SlowStoreTest.kt",
                "SlowStoreTest",
                "Store().rows()",
                annotation = """@org.junit.jupiter.api.Tag("heavy")""",
            )
            write(SCREEN, "class Screen { fun rows() = Store().rows() }")
            write("app/src/main/kotlin/Pager.kt", "class Pager { fun size() = 42 }")
            writeTest("app/src/test/kotlin/ScreenTest.kt", "ScreenTest", "Screen().rows()")
            writeTest("app/src/test/kotlin/PagerTest.kt", "PagerTest", "Pager().size()")
            repository.commitAsRemoteDefaultBranch()
        }

    @Test
    fun `affectedCheck runs the tests a change reaches, dependent modules included, and fails with them`() {
        val sample = twoModules()

        val unchanged = sample.run("affectedCheck")

        assertEquals(TaskOutcome.SUCCESS, unchanged.task(":data:affectedTest")?.outcome)
        assertEquals(mapOf("data" to emptySet(), "app" to emptySet()), sample.testsRunIn("data", "app"))

        sample.write(STORE, "class Store { fun rows() = 2 }")
        val edited = sample.run("affectedCheck")

        assertContains(edited.output, "Reusing configuration cache")
        assertEquals(
            mapOf("data" to setOf("storeTest"), "app" to setOf("screenTest")),
            sample.testsRunIn("data", "app"),
        )

        val rerun = sample.run("affectedCheck")

        assertContains(rerun.output, "Reusing configuration cache")
        listOf(":indexSources", ":data:testImpact", ":selectAffectedTests", ":data:affectedTest", ":app:affectedTest")
            .forEach { assertEquals(TaskOutcome.UP_TO_DATE, rerun.task(it)?.outcome, it) }

        sample.write(STORE, "class Store { fun rows() = 0 }")
        val broken = sample.runAndFail("affectedCheck")

        assertEquals(TaskOutcome.FAILED, broken.task(":data:affectedTest")?.outcome)
    }

    @Test
    fun `a changed build file runs every fast test and says that it may take over a minute`() {
        val sample = twoModules()
        val settings = sample.read("settings.gradle.kts")
        sample.write(
            "settings.gradle.kts",
            settings.replaceFirst("pluginManagement {", """pluginManagement { includeBuild("tools/build-logic");"""),
        )
        sample.write("tools/build-logic/settings.gradle.kts", "")
        repository.commitAsRemoteDefaultBranch()
        sample.write("app/build.gradle.kts", sample.read("app/build.gradle.kts") + "\nversion = 2")
        sample.write("tools/build-logic/src/main/resources/defaults.txt", "strict")
        sample.write(STORE, "class Store { fun rows() = 2 }")
        val notice = "The build changed (app/build.gradle.kts, tools/build-logic/src/main/resources/defaults.txt), " +
            "so every fast test runs. This may take over a minute."

        val result = sample.run("affectedCheck")

        assertContains(result.output, notice)
        assertEquals(
            mapOf("data" to setOf("storeTest", "otherTest"), "app" to setOf("screenTest", "pagerTest")),
            sample.testsRunIn("data", "app"),
        )

        sample.write(STORE, "class Store { fun rows() = 3 }")
        val edited = sample.run("affectedCheck")

        assertEquals(TaskOutcome.UP_TO_DATE, edited.task(":selectAffectedTests")?.outcome)
        assertEquals(1, edited.output.split(notice).size - 1, "The notice is given once for both modules.")
    }

    @Test
    fun `a test that only an annotated field declares runs when the build or code it uses changes`() {
        val sample = twoModules()
        sample.write(
            "data/build.gradle.kts",
            """
            plugins { id("conventions.kotlin-jvm") }

            dependencies { testImplementation("com.tngtech.archunit:archunit-junit5:1.4.1") }
            """,
        )
        sample.write(
            "data/src/test/kotlin/RulesTest.kt",
            """
            import com.tngtech.archunit.junit.AnalyzeClasses
            import com.tngtech.archunit.junit.ArchTest
            import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes

            @AnalyzeClasses(packages = ["sample"])
            class RulesTest {
                @field:ArchTest
                val publicStores =
                    classes().that().areAssignableTo(Store::class.java).should().bePublic().allowEmptyShould(true)
            }
            """,
        )
        repository.commitAsRemoteDefaultBranch()

        sample.write("app/build.gradle.kts", sample.read("app/build.gradle.kts") + "\nversion = 2")
        sample.run("affectedCheck")

        assertEquals(setOf("storeTest", "otherTest", "publicStores"), sample.testsRunBy("affectedTest", "data"))

        repository.commitAsRemoteDefaultBranch()
        sample.write(STORE, "class Store { fun rows() = 2 }")
        sample.run("affectedCheck")

        assertEquals(setOf("storeTest", "publicStores"), sample.testsRunBy("affectedTest", "data"))
    }

    @Test
    fun `a const that a file newly uses runs the file's tests when it changes`() {
        val sample = twoModules()
        sample.run("affectedCheck")

        sample.write("app/src/main/kotlin/Pager.kt", "class Pager { fun size() = LIMIT * 2 }")
        val newUse = sample.run("affectedCheck")

        assertContains(newUse.output, "Reusing configuration cache")
        repository.commitAsRemoteDefaultBranch()
        sample.write("data/src/main/kotlin/Limit.kt", "const val LIMIT = 22")
        sample.run("affectedCheck")

        assertEquals(mapOf("data" to emptySet(), "app" to setOf("pagerTest")), sample.testsRunIn("data", "app"))
    }

    @Test
    fun `a flipped feature flag runs the tests of a module that only names the flag`() {
        val sample = twoModules()
        sample.write(
            "data/build.gradle.kts",
            """
            plugins {
                id("conventions.kotlin-jvm")
                id("conventions.feature-flags")
            }
            """,
        )
        sample.write("data/features.toml", """BIG_PAGES = ["canary"]""")
        sample.write(
            "app/src/main/kotlin/Pager.kt",
            """
            import dev.marzahn.conventions.features.Features

            class Pager { fun size() = if (Features.BIG_PAGES) 42 else 21 }
            """,
        )
        repository.commitAsRemoteDefaultBranch()

        sample.write("data/features.toml", """BIG_PAGES = ["canary", "release"]""")
        sample.run("affectedCheck")

        assertEquals(setOf("screenTest", "pagerTest"), sample.testsRunBy("affectedTest", "app"))
    }

    private fun modulesWithDeviceTests(): SampleBuild =
        SampleBuild(dir.root, "conventions.affected-check", "").apply {
            include(":shared", ":app")
            write(
                "shared/build.gradle.kts",
                """
                import dev.marzahn.conventions.gradle.CopyPasteCheck

                plugins { id("conventions.kmp-library") }

                kotlin {
                    android {
                        namespace = "sample.shared"
                        withJava()
                        withDeviceTest {}
                    }
                    sourceSets {
                        val deviceFixtures by creating
                        named("androidDeviceTest") {
                            dependsOn(deviceFixtures)
                            kotlin.srcDir("onDevice/kotlin")
                        }
                    }
                }

                tasks.named<CopyPasteCheck>("cpdCheck") {
                    baselineFiles.setFrom(rootProject.file("gradle/cpd-baseline.txt"))
                }
                """,
            )
            write(
                "app/build.gradle.kts",
                """
                plugins { id("conventions.android-app") }

                android {
                    namespace = "sample.app"
                    sourceSets {
                        getByName("test").kotlin.directories.add("src/bothTests/kotlin")
                        getByName("androidTest").kotlin.directories.addAll(listOf("onDevice", "src/bothTests/kotlin"))
                    }
                }
                """,
            )
            write("app/src/main/AndroidManifest.xml", "<manifest />")
            writeTest("shared/src/jvmTest/kotlin/ClockTest.kt", "ClockTest", "")
            writeTest("app/src/test/kotlin/WakeTest.kt", "WakeTest", "")
            repository.commitAsRemoteDefaultBranch()
        }

    private fun SampleBuild.testClassesSelectedIn(vararg modules: String): Map<String, List<String>> =
        modules.associateWith { read("$it/build/affected-check/selected-tests.txt").lines().filter(String::isNotEmpty) }

    @Test
    fun `device tests and copy-paste baselines select no test, wherever the build keeps them`() {
        val sample = modulesWithDeviceTests()
        listOf(
            "shared/src/androidDeviceTest/kotlin/ClockDeviceTest.kt",
            "shared/onDevice/kotlin/ZoneDeviceTest.kt",
            "app/src/androidTest/kotlin/WakeDeviceTest.kt",
            "app/onDevice/SleepDeviceTest.kt",
        ).forEach { path -> sample.write(path, "class ${path.substringAfterLast('/').removeSuffix(".kt")}") }
        sample.write("shared/src/androidDeviceTest/java/ClockDevice.java", "class ClockDevice {}")
        sample.write("app/src/androidTest/java/WakeDevice.java", "class WakeDevice {}")
        sample.write("gradle/cpd-baseline.txt", "")
        sample.write("app/config/cpd/baseline.txt", "")

        sample.run("selectAffectedTests")

        assertEquals(
            mapOf("shared" to emptyList(), "app" to emptyList()),
            sample.testClassesSelectedIn("shared", "app"),
        )
        assertEquals("", sample.read("build/affected-check/changed-build-files.txt"))

        sample.write("shared/src/deviceFixtures/kotlin/Fixture.kt", "class Fixture")
        sample.write("app/src/bothTests/kotlin/Names.kt", "typealias Names = List<String>")
        sample.run("selectAffectedTests")

        assertEquals(
            mapOf("shared" to listOf("ClockTest"), "app" to listOf("NamesKt", "WakeTest")),
            sample.testClassesSelectedIn("shared", "app"),
        )
    }

    @Test
    fun `an expect file and a resource of a KMP library run the tests that reach them, in an Android app too`() {
        val sample = SampleBuild(dir.root, "conventions.affected-check", "").apply {
            include(":shared", ":app")
            write(
                "shared/build.gradle.kts",
                """
                plugins { id("conventions.kmp-library") }

                kotlin { android { namespace = "sample.shared" } }
                """,
            )
            write(
                "app/build.gradle.kts",
                """
                plugins { id("conventions.android-app") }

                android { namespace = "sample.app" }

                dependencies { implementation(project(":shared")) }
                """,
            )
            write("app/src/main/AndroidManifest.xml", "<manifest />")
            write("shared/src/commonMain/kotlin/Clock.kt", "expect fun now(): Long")
            write("shared/src/jvmMain/kotlin/Clock.jvm.kt", "actual fun now(): Long = 1")
            write("shared/src/androidMain/kotlin/Clock.android.kt", "actual fun now(): Long = 2")
            write("shared/src/commonMain/kotlin/Zone.kt", "class Zone")
            writeTest("shared/src/jvmTest/kotlin/ClockTest.kt", "ClockTest", "now()")
            writeTest("shared/src/jvmTest/kotlin/ZoneTest.kt", "ZoneTest", "Zone()")
            writeTest("app/src/test/kotlin/WakeTest.kt", "WakeTest", "now()")
            writeTest("app/src/test/kotlin/AloneTest.kt", "AloneTest", "")
            repository.commitAsRemoteDefaultBranch()
        }

        sample.write("shared/src/commonMain/kotlin/Clock.kt", "expect fun now(): kotlin.Long")
        sample.run("affectedCheck")

        assertEquals(
            mapOf("shared" to setOf("clockTest"), "app" to setOf("wakeTest")),
            sample.testsRunIn("shared", "app"),
        )

        repository.commitAsRemoteDefaultBranch()
        sample.write("shared/src/commonMain/resources/zones.txt", "UTC")
        sample.run("affectedCheck")

        assertEquals(
            mapOf("shared" to setOf("clockTest", "zoneTest"), "app" to setOf("wakeTest")),
            sample.testsRunIn("shared", "app"),
        )

        sample.run("recordTestDurations")

        assertEquals(
            listOf(":app\tAloneTest", ":app\tWakeTest", ":shared\tClockTest", ":shared\tZoneTest"),
            sample.read("test-durations.txt").trim().lines().map { it.substringBeforeLast('\t') },
        )
    }
}
