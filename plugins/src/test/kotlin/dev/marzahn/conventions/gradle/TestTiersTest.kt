package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

@Category(SampleBuilds::class)
class TestTiersTest {
    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun `a JVM module's heavy tests run in heavyTest only`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.kotlin-jvm",
            """
            dependencies {
                testImplementation("junit:junit:4.13.2")
            }
            """,
        )
        sample.writeTests("src/test/kotlin", "Unit")

        val fastCheck = sample.run("fastCheck")

        assertEquals(setOf("quickUnit", "legacyQuickUnit"), sample.testsRunBy("fastTest"))
        assertNull(fastCheck.task(":heavyTest"))
        assertNull(fastCheck.task(":test"))

        val check = sample.run("check")

        assertEquals(setOf("quickUnit", "legacyQuickUnit"), sample.testsRunBy("test"))
        assertNull(check.task(":heavyTest"))

        sample.run("heavyTest")

        assertEquals(setOf("slowUnit", "legacySlowUnit"), sample.testsRunBy("heavyTest"))
    }

    @Test
    fun `an Android app's heavy tests run in heavyTest only, those of its release unit tests included`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.android-app",
            """
            android {
                namespace = "sample.app"
            }

            androidComponents {
                beforeVariants(selector().withBuildType("release")) { variant ->
                    variant.hostTests.getValue("UnitTest").enable = true
                }
            }

            dependencies {
                testImplementation("junit:junit:4.13.2")
            }
            """,
        )
        sample.write("src/main/AndroidManifest.xml", "<manifest />")
        sample.writeTests("src/test/kotlin", "Shared")
        sample.writeTests("src/testRelease/kotlin", "Release")

        val check = sample.run("check")

        assertEquals(setOf("quickShared", "legacyQuickShared"), sample.testsRunBy("testDebugUnitTest"))
        assertEquals(
            setOf("quickShared", "legacyQuickShared", "quickRelease", "legacyQuickRelease"),
            sample.testsRunBy("testReleaseUnitTest"),
        )
        assertNull(check.task(":heavyTest"))
        assertNull(check.task(":testReleaseUnitTestHeavy"))

        sample.run("fastCheck", "heavyTest")

        assertEquals(setOf("quickShared", "legacyQuickShared"), sample.testsRunBy("fastTest"))
        assertEquals(setOf("slowShared", "legacySlowShared"), sample.testsRunBy("heavyTest"))
        assertEquals(
            setOf("slowShared", "legacySlowShared", "slowRelease", "legacySlowRelease"),
            sample.testsRunBy("testReleaseUnitTestHeavy"),
        )
    }

    @Test
    fun `a KMP library's heavy tests run in heavyTest only, its Android host tests included`() {
        val sample = kmpLibraryWithHostTests()
        sample.writeTests("src/jvmTest/kotlin", "Jvm")
        sample.writeTests("src/androidHostTest/kotlin", "Host")

        val check = sample.run("check")

        assertEquals(setOf("quickJvm", "legacyQuickJvm"), sample.testsRunBy("jvmTest"))
        assertEquals(setOf("quickHost", "legacyQuickHost"), sample.testsRunBy("testAndroidHostTest"))
        assertNull(check.task(":heavyTest"))
        assertNull(check.task(":testAndroidHostTestHeavy"))

        sample.run("fastCheck", "heavyTest")

        assertEquals(setOf("quickJvm", "legacyQuickJvm"), sample.testsRunBy("fastTest"))
        assertEquals(setOf("slowJvm", "legacySlowJvm"), sample.testsRunBy("heavyTest"))
        assertEquals(setOf("slowHost", "legacySlowHost"), sample.testsRunBy("testAndroidHostTestHeavy"))

        val named = sample.runAndFail("jvmTest", "--tests", "*TierJvmTest.slowJvm")

        assertContains(named.output, "No tests found for given includes")
    }

    @Test
    fun `a failing heavy Android host test fails heavyTest and leaves the module's other heavy tests running`() {
        val sample = kmpLibraryWithHostTests()
        sample.write(
            "src/androidHostTest/kotlin/sample/BrokenHostTest.kt",
            """
            package sample

            import kotlin.test.Test
            import org.junit.jupiter.api.Tag

            @Tag("heavy")
            class BrokenHostTest {
                @Test
                fun brokenHost() {
                    error("broken")
                }
            }
            """,
        )

        val hostTestsOnly = sample.runAndFail("heavyTest", "--continue")

        assertEquals(TaskOutcome.NO_SOURCE, hostTestsOnly.task(":heavyTest")?.outcome)
        assertEquals(TaskOutcome.FAILED, hostTestsOnly.task(":testAndroidHostTestHeavy")?.outcome)

        sample.writeTests("src/jvmTest/kotlin", "Jvm")
        sample.runAndFail("heavyTest", "--continue")

        assertEquals(setOf("slowJvm", "legacySlowJvm"), sample.testsRunBy("heavyTest"))
        assertEquals(setOf("brokenHost"), sample.testsRunBy("testAndroidHostTestHeavy"))

        val unchanged = sample.runAndFail("heavyTest", "--continue")

        assertEquals(TaskOutcome.UP_TO_DATE, unchanged.task(":heavyTest")?.outcome)
        assertEquals(TaskOutcome.FAILED, unchanged.task(":testAndroidHostTestHeavy")?.outcome)
    }

    @Test
    fun `a test task the app registers keeps its heavy tests`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.kotlin-jvm",
            """
            dependencies {
                testImplementation("junit:junit:4.13.2")
            }

            tasks.register<Test>("appTest") {
                testClassesDirs = sourceSets.test.get().output.classesDirs
                classpath = sourceSets.test.get().runtimeClasspath
            }
            """,
        )
        sample.writeTests("src/test/kotlin", "Unit")

        sample.run("appTest")

        assertEquals(
            setOf("quickUnit", "slowUnit", "legacyQuickUnit", "legacySlowUnit"),
            sample.testsRunBy("appTest"),
        )
    }

    @Test
    fun `a test with a tag of the app's own runs only in the app's own task, which affectedCheck can run too`() {
        val sample = kmpLibraryWithHostTests(
            """
            apply(plugin = "conventions.affected-check")

            val jvmTests = kotlin.jvm().compilations.getByName("test")
            val romTest = tasks.register<Test>("romTest") {
                testClassesDirs = jvmTests.output.classesDirs
                classpath = files(jvmTests.output.allOutputs, jvmTests.runtimeDependencyFiles)
                useJUnitPlatform { includeTags("rom") }
            }
            tasks.named("affectedCheck") { dependsOn(romTest) }
            tasks.withType<Test>().toList()

            testTiers { ownTags.add("rom") }
            """,
        )
        SampleRepository(dir.root).commitAsRemoteDefaultBranch()
        mapOf("src/jvmTest/kotlin" to "Jvm", "src/androidHostTest/kotlin" to "Host").forEach { (sources, suffix) ->
            sample.writeTests(sources, suffix)
            sample.write(
                "$sources/sample/Rom${suffix}Test.kt",
                """
                package sample

                import kotlin.test.Test
                import org.junit.jupiter.api.Tag

                @Tag("rom")
                class Rom${suffix}Test {
                    @Test
                    fun rom$suffix() = Unit

                    @Tag("heavy")
                    @Test
                    fun slowRom$suffix() = Unit
                }
                """,
            )
        }

        sample.run("affectedCheck", "fastTest", "jvmTest", "testAndroidHostTest", "heavyTest")

        listOf("affectedTest", "fastTest", "jvmTest").forEach { testTask ->
            assertEquals(setOf("quickJvm", "legacyQuickJvm"), sample.testsRunBy(testTask), testTask)
        }
        assertEquals(setOf("quickHost", "legacyQuickHost"), sample.testsRunBy("testAndroidHostTest"))
        assertEquals(setOf("slowJvm", "legacySlowJvm"), sample.testsRunBy("heavyTest"))
        assertEquals(setOf("slowHost", "legacySlowHost"), sample.testsRunBy("testAndroidHostTestHeavy"))
        assertEquals(setOf("romJvm", "slowRomJvm"), sample.testsRunBy("romTest"))
    }

    @Test
    fun `a module whose tests are all heavy passes check, and naming one on the plain task fails`() {
        val sample = SampleBuild(dir.root, "conventions.kotlin-jvm", "")
        sample.write(
            "src/test/kotlin/sample/OnlyHeavyTest.kt",
            """
            package sample

            import kotlin.test.Test
            import org.junit.jupiter.api.Tag

            @Tag("heavy")
            class OnlyHeavyTest {
                @Test
                fun slow() = Unit
            }
            """,
        )

        sample.run("check", "fastCheck")
        val named = sample.runAndFail("test", "--tests", "*OnlyHeavyTest")

        assertContains(named.output, "No tests found for given includes")
    }

    @Test
    fun `a module without heavy tests passes heavyTest`() {
        val sample = SampleBuild(dir.root, "conventions.kotlin-jvm", "")
        sample.write(
            "src/test/kotlin/sample/OnlyFastTest.kt",
            """
            package sample

            import kotlin.test.Test

            class OnlyFastTest {
                @Test
                fun quick() = Unit
            }
            """,
        )

        sample.run("heavyTest")

        assertEquals(emptySet(), sample.testsRunBy("heavyTest"))
    }

    private fun kmpLibraryWithHostTests(ownSetup: String = "") = SampleBuild(
        dir.root,
        "conventions.kmp-library",
        ownSetup.trimIndent() + "\n" + """
        kotlin {
            android {
                namespace = "sample.library"
                withHostTest {}
            }

            sourceSets {
                named("jvmTest") {
                    dependencies {
                        implementation("junit:junit:4.13.2")
                    }
                }
                named("androidHostTest") {
                    dependencies {
                        implementation(project.dependencies.platform(conventions.junit.bom))
                        implementation("org.jetbrains.kotlin:kotlin-test-junit5")
                        implementation("junit:junit:4.13.2")
                        implementation("$CONVENTIONS_GROUP:testing:$CONVENTIONS_VERSION")
                        runtimeOnly("org.junit.platform:junit-platform-launcher")
                        runtimeOnly("org.junit.vintage:junit-vintage-engine")
                    }
                }
            }
        }
        """.trimIndent(),
    )

    private fun SampleBuild.writeTests(sourceDirectory: String, suffix: String) {
        write(
            "$sourceDirectory/sample/Tier${suffix}Test.kt",
            """
            package sample

            import kotlin.test.Test
            import org.junit.jupiter.api.Tag

            class Tier${suffix}Test {
                @Test
                fun quick$suffix() = Unit

                @Tag("heavy")
                @Test
                fun slow$suffix() = Unit
            }
            """,
        )
        write(
            "$sourceDirectory/sample/Legacy${suffix}Test.kt",
            """
            package sample

            import dev.marzahn.conventions.testing.Heavy
            import org.junit.Test
            import org.junit.experimental.categories.Category

            class Legacy${suffix}Test {
                @Test
                fun legacyQuick$suffix() = Unit

                @Category(Heavy::class)
                @Test
                fun legacySlow$suffix() = Unit
            }
            """,
        )
    }
}
