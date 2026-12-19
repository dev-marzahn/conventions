package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.rules.TemporaryFolder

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
