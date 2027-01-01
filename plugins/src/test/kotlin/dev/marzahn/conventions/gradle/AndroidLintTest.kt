package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

@Category(SampleBuilds::class)
class AndroidLintTest {
    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun `release lint errors prevent both APK and bundle packaging`() {
        val sample = app()
        sample.write("src/main/kotlin/sample/Shipped.kt", hardCodedSdCard("Shipped"))

        for (task in listOf("assembleRelease", "bundleRelease")) {
            repeat(2) {
                val result = sample.runAndFail(task, "--continue")
                assertEquals(TaskOutcome.FAILED, result.task(":lintRelease")?.outcome)
                assertContains(result.output, "[SdCardPath]")
                assertNull(result.task(":packageRelease"))
                assertNull(result.task(":packageReleaseBundle"))
                assertEquals(emptySet(), releaseArtifacts(), task)
            }
        }
    }

    @Test
    fun `a clean flavored release lints once for both APK and bundle`() {
        val sample = app(
            """
            flavorDimensions += "tier"
            productFlavors.create("free") { dimension = "tier" }
            """,
        )
        val result = sample.run("assembleFreeRelease", "bundleFreeRelease")
        val tasks = result.tasks.map { it.path }
        assertEquals(1, tasks.count { it == ":lintFreeRelease" })
        assertFalse(tasks.any { it.startsWith(":lintVital") })
        assertEquals(setOf("apk", "aab"), releaseArtifacts())
    }

    @Test
    fun `release lint passes on a catalog AGP older than the running one, flagged without network`() {
        val sample = app()
        sample.write(
            "gradle/libs.versions.toml",
            """
            [plugins]
            android-application = { id = "com.android.application", version = "8.0.0" }
            """,
        )

        val result = sample.run("assembleRelease")
        assertEquals(TaskOutcome.SUCCESS, result.task(":lintRelease")?.outcome)
        assertEquals(setOf("apk"), releaseArtifacts())
    }

    private fun releaseArtifacts() = dir.root.resolve("build/outputs").walk()
        .filter { it.isFile }.map { it.extension }.toSet().intersect(setOf("apk", "aab"))

    private fun app(androidConfig: String = ""): SampleBuild {
        val sample = SampleBuild(
            dir.root,
            "conventions.android-app",
            """
            android {
                namespace = "sample.app"
                defaultConfig.versionCode = 1
                $androidConfig
            }

            dependencies {
                testImplementation("junit:junit:4.13.2")
            }
            """,
        )
        sample.write(
            "src/main/AndroidManifest.xml",
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <application android:name="sample.App" android:icon="@android:drawable/ic_menu_info_details" />
            </manifest>
            """,
        )
        sample.write("src/main/kotlin/sample/App.kt", "package sample\nclass App : android.app.Application()")
        return sample
    }

    @Test
    fun `an Android app skips lint in check and fastCheck and excludes test sources from lint`() {
        val sample = app()
        sample.write("src/main/kotlin/sample/Shipped.kt", hardCodedSdCard("Shipped"))
        sample.write(
            "src/test/kotlin/sample/OnlyInTests.kt",
            """
            package sample

            import org.junit.Ignore
            import org.junit.Test

            class OnlyInTests {
                @Ignore
                @Test
                fun skipped() = Unit
            }
            """,
        )

        assertNoLintTaskIn(sample.run("check", "fastCheck", "--dry-run").output)

        sample.runAndFail("lint")
        val report = sample.read("build/reports/lint-results-debug.txt")

        assertContains(report, "Shipped.kt:4: Error: Do not hardcode \"/sdcard/\"")
        assertFalse("[IgnoreWithoutReason]" in report, "Lint skips test sources, even its checks for tests:\n$report")
    }

    @Test
    fun `a KMP library lints its Android code only in lint, not in check or fastCheck`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.kmp-library",
            """
            kotlin {
                android {
                    namespace = "sample.library"
                }
            }
            """,
        )
        sample.write("src/androidMain/kotlin/sample/Shipped.kt", hardCodedSdCard("Shipped"))
        sample.write("src/jvmMain/kotlin/sample/Desktop.kt", hardCodedSdCard("Desktop"))

        assertNoLintTaskIn(sample.run("check", "fastCheck", "--dry-run").output)

        val lint = sample.runAndFail("lint").output

        assertContains(lint, "Shipped.kt")
        assertContains(lint, "[SdCardPath]")
        assertFalse("Desktop.kt" in lint, "Lint leaves the JVM target alone.")
    }

    private fun assertNoLintTaskIn(dryRun: String) {
        assertFalse(Regex(":lint\\w*").containsMatchIn(dryRun), "A lint task ran in check or fastCheck:\n$dryRun")
    }

    private fun hardCodedSdCard(objectName: String) =
        """
        package sample

        object $objectName {
            val downloads = "/sdcard/Download"
        }
        """
}
