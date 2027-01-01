package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

@Category(SampleBuilds::class)
class DetektPluginTest {
    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun `check fails on a finding of the typed analysis under the shared config`() {
        val sample = SampleBuild(dir.root, "conventions.detekt", """apply(plugin = "org.jetbrains.kotlin.jvm")""")
        sample.write(
            "src/main/kotlin/sample/Sample.kt",
            """
            package sample

            annotation class Composable

            @Composable
            fun Greeting() = Unit

            fun length(text: String): Int = text?.length ?: 0
            """,
        )

        val result = sample.runAndFail("check")

        assertEquals(TaskOutcome.FAILED, result.task(":detektMain")?.outcome)
        assertContains(result.output, "[UnnecessarySafeCall]")
        assertFalse("[FunctionNaming]" in result.output, "The shared config lets @Composable functions be PascalCase.")
    }

    @Test
    fun `check and fastCheck fail on a generated serializer, and pass on the serializer function`() {
        val sample = serializationSample("Note.serializer()")

        listOf("check", "fastCheck").forEach { task ->
            val result = sample.runAndFail(task)

            assertEquals(TaskOutcome.FAILED, result.task(":detektMain")?.outcome, task)
            assertContains(result.output, "Execution failed for task ':detektMain'")
            assertContains(
                result.output,
                "Note.kt:9:27 detekt can't resolve this code: UNRESOLVED_REFERENCE: Unresolved reference 'serializer'.",
            )
        }

        writeNote(sample, "serializer<Note>()")

        val resolved = sample.run("check", "fastCheck")

        assertEquals(TaskOutcome.SUCCESS, resolved.task(":detektMain")?.outcome)
    }

    @Test
    fun `an app turns UnresolvedCode off in its own config`() {
        val sample = serializationSample("Note.serializer()")
        sample.write("config/detekt/detekt.yml", "conventions:\n  UnresolvedCode:\n    active: false")

        assertEquals(TaskOutcome.SUCCESS, sample.run("detektMain").task(":detektMain")?.outcome)
    }

    @Test
    fun `untyped detekt stays out of check, and a build that wires it back in fails`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.detekt",
            """
            apply(plugin = "org.jetbrains.kotlin.jvm")

            if (providers.gradleProperty("wireUntypedDetekt").isPresent) {
                tasks.named("check") {
                    dependsOn(provider { tasks.getByName("detekt") })
                }
            }
            """,
        )

        val dryRun = sample.run("check", "--dry-run").output

        assertContains(dryRun, ":detektMain SKIPPED")
        assertFalse(":detekt SKIPPED" in dryRun, "Untyped detekt ran in check:\n$dryRun")

        val rewired = sample.runAndFail("check", "--dry-run", "-PwireUntypedDetekt").output

        assertContains(rewired, ":detekt is wired into :check")
    }

    @Test
    fun `an Android app's check fails on an API above the minSdk it sets`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.android-app",
            """
            android {
                namespace = "sample.app"
                defaultConfig {
                    minSdk = 31
                }
            }
            """,
        )
        sample.write("src/main/AndroidManifest.xml", "<manifest />")
        sample.write("src/main/kotlin/sample/Recents.kt", HIDE_FROM_RECENTS)

        val result = sample.runAndFail("check")

        assertContains(result.output, "$RECENTS_CALL requires API 33 (minSdk 31)")
    }

    @Test
    fun `an Android app runs the catalog's compose-rules on the shared detekt`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.android-app",
            """
            android {
                namespace = "sample.app"
            }

            dependencies {
                detektPlugins(conventions.compose.rules.detekt)
            }
            """,
        )
        sample.write("src/main/AndroidManifest.xml", "<manifest />")
        sample.write(
            "src/main/kotlin/androidx/compose/runtime/Composable.kt",
            """
            package androidx.compose.runtime

            annotation class Composable
            """,
        )
        sample.write(
            "src/main/kotlin/sample/Greeting.kt",
            """
            package sample

            import androidx.compose.runtime.Composable

            @Composable
            fun Greeting(name: String) {
                println(name)
            }
            """,
        )

        val result = sample.runAndFail("detektDebug")

        assertContains(result.output, "[UnnecessaryComposable]")
    }

    @Test
    fun `detekt settings a consumer sets once in its root build reach every module's detekt`() {
        val sample = SampleBuild(dir.root, "conventions.kotlin-jvm", "")
        sample.write(
            "build.gradle.kts",
            """
            plugins {
                ${SampleBuild.pluginRequest("conventions.kotlin-jvm")} apply false
            }

            subprojects {
                pluginManager.withPlugin("dev.detekt") {
                    extensions.configure<dev.detekt.gradle.extensions.DetektExtension> {
                        buildUponDefaultConfig = false
                    }
                }
            }
            """,
        )
        sample.include("first", "second")
        listOf("first", "second").forEach { module ->
            sample.write("$module/build.gradle.kts", """plugins { id("conventions.kotlin-jvm") }""")
            sample.write("$module/src/main/kotlin/sample/$module/Sample.kt", emptyFunction("sample.$module"))
        }

        val result = sample.run("check")

        assertEquals(TaskOutcome.SUCCESS, result.task(":first:detektMain")?.outcome)
        assertEquals(TaskOutcome.SUCCESS, result.task(":second:detektMain")?.outcome)
    }

    @Test
    fun `the root's config-detekt-detekt yml applies to every module after the shared config`() {
        val sample = SampleBuild(dir.root, "conventions.detekt", """apply(plugin = "org.jetbrains.kotlin.jvm")""")
        sample.write(
            "config/detekt/detekt.yml",
            """
            empty-blocks:
              EmptyFunctionBlock:
                active: false
            """,
        )
        sample.write("src/main/kotlin/sample/Sample.kt", emptyFunction("sample"))

        val result = sample.run("check")

        assertEquals(TaskOutcome.SUCCESS, result.task(":detektMain")?.outcome)
    }

    @Test
    fun `a file outside the folder of its package is reported`() {
        val sample = SampleBuild(dir.root, "conventions.detekt", """apply(plugin = "org.jetbrains.kotlin.jvm")""")
        sample.write("src/main/kotlin/Size.kt", "package sample\n\nfun size(text: String): Int = text.length")

        val result = sample.runAndFail("detektMain")

        assertContains(result.output, "[InvalidPackageDeclaration]")
    }

    @Test
    fun `typed detekt skips sources generated under the build directory`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.detekt",
            """
            apply(plugin = "org.jetbrains.kotlin.jvm")

            the<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension>().sourceSets.named("main") {
                kotlin.srcDir(layout.buildDirectory.dir("generated/sample/kotlin"))
            }
            """,
        )
        sample.write("build/generated/sample/kotlin/sample/generated/Generated.kt", emptyFunction("sample.generated"))
        sample.writeKotlinClass("src/main/kotlin", "Handwritten")

        val result = sample.run("check")

        assertEquals(TaskOutcome.SUCCESS, result.task(":detektMain")?.outcome)
    }

    @Test
    fun `a KMP library's check fails on an Android API above the shared minSdk, and on its host tests`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.kmp-library",
            """
            kotlin {
                android {
                    namespace = "sample.library"
                    withHostTest {}
                }
            }
            """,
        )
        sample.writeKotlinClass("src/jvmMain/kotlin", "Desktop")
        sample.write("src/androidMain/kotlin/sample/Recents.kt", HIDE_FROM_RECENTS)
        sample.write(
            "src/androidHostTest/kotlin/sample/Caller.kt",
            """
            package sample

            import android.app.Activity

            fun caller(activity: Activity): String = activity.callingPackage ?: ""
            """,
        )

        val result = sample.runAndFail("check", "--continue")

        assertContains(result.output, "$RECENTS_CALL requires API 33 (minSdk 26)")
        assertContains(result.output, Regex("""Caller\.kt.*\[UseOrEmpty]"""))
    }

    @Test
    fun `an Android app checks its debug variant, and leaves release, androidTest and other build types to nightly`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.android-app",
            """
            android {
                namespace = "sample.app"
                buildTypes {
                    create("benchmark") {
                        initWith(getByName("release"))
                    }
                }
            }
            """,
        )
        sample.write("src/main/AndroidManifest.xml", "<manifest />")

        assertDetektSplit(
            sample,
            checked = listOf(":detektDebug", ":detektDebugUnitTest"),
            nonDebug = listOf(":detektRelease", ":detektDebugAndroidTest", ":detektBenchmark"),
        )
    }

    @Test
    fun `a KMP library checks its JVM, androidMain and host tests, and leaves device tests to nightly`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.kmp-library",
            """
            kotlin {
                android {
                    namespace = "sample.library"
                    withHostTest {}
                    withDeviceTest {}
                }
            }
            """,
        )

        assertDetektSplit(
            sample,
            checked = listOf(":detektMainJvm", ":detektTestJvm", ":detektMainAndroid", ":detektHostTestAndroid"),
            nonDebug = listOf(":detektDeviceTestAndroid"),
        )
    }

    @Test
    fun `a library checks its debug variant and fixtures, and a test module leaves every variant to nightly`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.detekt",
            """
            subprojects {
                apply(plugin = "conventions.detekt")
            }
            """,
        )
        includeAndroidModule(sample, "app", "com.android.application")
        includeAndroidModule(sample, "library", "com.android.library", "testFixtures { enable = true }")
        includeAndroidModule(sample, "benchmark", "com.android.test", """targetProjectPath = ":app"""")

        assertDetektSplit(
            sample,
            checked = listOf(
                ":library:detektDebug",
                ":library:detektDebugUnitTest",
                ":library:detektDebugTestFixtures",
            ),
            nonDebug = listOf(
                ":library:detektRelease",
                ":library:detektReleaseTestFixtures",
                ":library:detektDebugAndroidTest",
                ":benchmark:detektDebug",
            ),
            checkTasks = listOf("check"),
        )
    }

    private fun serializationSample(serializerOfNote: String): SampleBuild {
        val sample = SampleBuild(
            dir.root,
            "conventions.kotlin-jvm",
            "dependencies { implementation(conventions.kotlinx.serialization.json) }",
            catalogPlugins = listOf("kotlin.serialization"),
        )
        writeNote(sample, serializerOfNote)
        return sample
    }

    private fun writeNote(sample: SampleBuild, serializerOfNote: String) {
        sample.write(
            "src/main/kotlin/sample/Note.kt",
            """
            package sample

            import kotlinx.serialization.Serializable
            import kotlinx.serialization.serializer

            @Serializable
            class Note(val text: String)

            val noteSerializer = $serializerOfNote
            """,
        )
    }

    private fun includeAndroidModule(sample: SampleBuild, name: String, plugin: String, androidSettings: String = "") {
        sample.include(name)
        sample.write(
            "$name/build.gradle.kts",
            """
            plugins { id("$plugin") }

            android {
                namespace = "sample.$name"
                compileSdk = 36
                $androidSettings
            }
            """,
        )
    }

    private fun assertDetektSplit(
        sample: SampleBuild,
        checked: List<String>,
        nonDebug: List<String>,
        checkTasks: List<String> = listOf("check", "fastCheck"),
    ) {
        for (task in checkTasks) {
            assertRunsOnly(sample, task, runs = checked, skips = nonDebug)
        }
        assertRunsOnly(sample, "detektNonDebug", runs = nonDebug, skips = checked)
    }

    private fun assertRunsOnly(sample: SampleBuild, task: String, runs: List<String>, skips: List<String>) {
        val dryRun = sample.run(task, "--dry-run").output
        runs.forEach { assertContains(dryRun, "$it SKIPPED", message = "$it missing from $task") }
        skips.forEach { assertFalse("$it SKIPPED" in dryRun, "$it ran in $task:\n$dryRun") }
    }

    private fun emptyFunction(packageName: String) =
        """
        package $packageName

        fun nothing() {}
        """

    private companion object {
        const val RECENTS_CALL = "android/app/Activity.setRecentsScreenshotEnabled(Z)V"

        const val HIDE_FROM_RECENTS = """
            package sample

            import android.app.Activity

            fun hideFromRecents(activity: Activity) {
                activity.setRecentsScreenshotEnabled(false)
            }
            """
    }
}
