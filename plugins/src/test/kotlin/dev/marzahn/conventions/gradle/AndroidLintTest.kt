package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class AndroidLintTest {
    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun `an Android app lints its shipped code only in lint, not in check or fastCheck, and skips its tests`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.android-app",
            """
            android {
                namespace = "sample.app"
            }

            dependencies {
                testImplementation("junit:junit:4.13.2")
            }
            """,
        )
        sample.write("src/main/AndroidManifest.xml", "<manifest />")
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
