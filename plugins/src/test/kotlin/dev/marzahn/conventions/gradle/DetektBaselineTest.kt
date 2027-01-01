package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

@Category(SampleBuilds::class)
class DetektBaselineTest {
    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun `a KMP library writes and reads a separate baseline file per target`() {
        val sample = kmpSample()
        sample.write(
            "src/jvmMain/kotlin/sample/JvmOnly.kt",
            """
            package sample

            fun jvmText(text: String?): String = text ?: ""
            """,
        )
        sample.write(
            "src/androidMain/kotlin/sample/AndroidOnly.kt",
            """
            package sample

            fun androidText(text: String?): String = text ?: ""
            """,
        )

        val baseline = sample.run("detektBaselineMainJvm", "detektBaselineMainAndroid")

        assertEquals(TaskOutcome.SUCCESS, baseline.task(":detektBaselineMainJvm")?.outcome)
        assertEquals(TaskOutcome.SUCCESS, baseline.task(":detektBaselineMainAndroid")?.outcome)
        assertFalse(dir.root.resolve("detekt-baseline-main.xml").exists())
        val jvmBaseline = sample.read("detekt-baseline-mainJvm.xml")
        val androidBaseline = sample.read("detekt-baseline-mainAndroid.xml")
        assertContains(jvmBaseline, "JvmOnly.kt")
        assertFalse("AndroidOnly.kt" in jvmBaseline)
        assertContains(androidBaseline, "AndroidOnly.kt")
        assertFalse("JvmOnly.kt" in androidBaseline)

        val check = sample.run("detektMainJvm", "detektMainAndroid")

        assertEquals(TaskOutcome.SUCCESS, check.task(":detektMainJvm")?.outcome)
        assertEquals(TaskOutcome.SUCCESS, check.task(":detektMainAndroid")?.outcome)
    }

    @Test
    fun `a KMP library with only the shared detekt-baseline-main xml still passes both targets`() {
        val sample = kmpSample()
        sample.write(
            "src/commonMain/kotlin/sample/SharedIssue.kt",
            """
            package sample

            fun sharedText(text: String?): String = text ?: ""
            """,
        )

        sample.run("detektBaselineMainJvm")
        val perTarget = dir.root.resolve("detekt-baseline-mainJvm.xml")
        assertTrue(perTarget.renameTo(dir.root.resolve("detekt-baseline-main.xml")))
        assertFalse(perTarget.exists())
        assertFalse(dir.root.resolve("detekt-baseline-mainAndroid.xml").exists())
        assertContains(sample.read("detekt-baseline-main.xml"), "SharedIssue.kt")

        val check = sample.run("detektMainJvm", "detektMainAndroid")

        assertEquals(TaskOutcome.SUCCESS, check.task(":detektMainJvm")?.outcome)
        assertEquals(TaskOutcome.SUCCESS, check.task(":detektMainAndroid")?.outcome)
    }

    @Test
    fun `a partially migrated KMP library reads its target baseline and falls back per target`() {
        val sample = kmpSample()
        sample.write(
            "src/jvmMain/kotlin/sample/JvmOnly.kt",
            """
            package sample

            fun jvmText(text: String?): String = text ?: ""
            """,
        )
        sample.write(
            "src/androidMain/kotlin/sample/AndroidOnly.kt",
            """
            package sample

            fun androidText(text: String?): String = text ?: ""
            """,
        )

        sample.run("detektBaselineMainJvm", "detektBaselineMainAndroid")
        val androidBaseline = dir.root.resolve("detekt-baseline-mainAndroid.xml")
        assertTrue(androidBaseline.renameTo(dir.root.resolve("detekt-baseline-main.xml")))
        assertFalse(androidBaseline.exists())
        val jvmBaseline = sample.read("detekt-baseline-mainJvm.xml")
        val legacyBaseline = sample.read("detekt-baseline-main.xml")
        assertContains(jvmBaseline, "JvmOnly.kt")
        assertFalse("AndroidOnly.kt" in jvmBaseline)
        assertContains(legacyBaseline, "AndroidOnly.kt")
        assertFalse("JvmOnly.kt" in legacyBaseline)

        val check = sample.run("detektMainJvm", "detektMainAndroid")

        assertEquals(TaskOutcome.SUCCESS, check.task(":detektMainJvm")?.outcome)
        assertEquals(TaskOutcome.SUCCESS, check.task(":detektMainAndroid")?.outcome)
    }

    @Test
    fun `a KMP library falls back to detekt's mangled legacy name for an extensionless baseline path`() {
        val sample = kmpSample(baselinePath = "config/baseline")
        sample.write(
            "src/commonMain/kotlin/sample/SharedIssue.kt",
            """
            package sample

            fun sharedText(text: String?): String = text ?: ""
            """,
        )

        sample.run("detektBaselineMainJvm")
        val perTarget = dir.root.resolve("config/baseline-mainJvm.baseline")
        assertTrue(perTarget.isFile)
        val legacy = dir.root.resolve("config/baseline-main.baseline")
        assertTrue(perTarget.renameTo(legacy))
        assertFalse(perTarget.exists())
        assertFalse(dir.root.resolve("config/baseline-mainAndroid.baseline").exists())
        assertContains(sample.read("config/baseline-main.baseline"), "SharedIssue.kt")

        val check = sample.run("detektMainJvm", "detektMainAndroid")

        assertEquals(TaskOutcome.SUCCESS, check.task(":detektMainJvm")?.outcome)
        assertEquals(TaskOutcome.SUCCESS, check.task(":detektMainAndroid")?.outcome)
    }

    @Test
    fun `a single-target KMP module keeps detekt-baseline-main xml`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.detekt",
            """
            kotlin {
                jvm()
                js {
                    nodejs()
                }
            }

            detekt {
                baseline = file("detekt-baseline.xml")
            }
            """,
            catalogPlugins = listOf("kotlin.multiplatform"),
        )
        sample.write(
            "src/jvmMain/kotlin/sample/SingleTarget.kt",
            """
            package sample

            fun singleText(text: String?): String = text ?: ""
            """,
        )

        sample.run("detektBaselineMainJvm")

        assertTrue(dir.root.resolve("detekt-baseline-main.xml").isFile)
        assertFalse(dir.root.resolve("detekt-baseline-mainJvm.xml").exists())
        assertContains(sample.read("detekt-baseline-main.xml"), "SingleTarget.kt")
        assertEquals(TaskOutcome.SUCCESS, sample.run("detektMainJvm").task(":detektMainJvm")?.outcome)
    }

    @Test
    fun `a JVM module keeps detekt-baseline-main xml`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.kotlin-jvm",
            """
            detekt {
                baseline = file("detekt-baseline.xml")
            }
            """,
        )
        sample.write(
            "src/main/kotlin/sample/JvmApp.kt",
            """
            package sample

            fun jvmText(text: String?): String = text ?: ""
            """,
        )

        sample.run("detektBaselineMain")

        assertTrue(dir.root.resolve("detekt-baseline-main.xml").isFile)
        assertContains(sample.read("detekt-baseline-main.xml"), "JvmApp.kt")
        assertEquals(TaskOutcome.SUCCESS, sample.run("detektMain").task(":detektMain")?.outcome)
    }

    @Test
    fun `code that detekt can't resolve passes once a baseline records it`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.kotlin-jvm",
            """
            dependencies { implementation(conventions.kotlinx.serialization.json) }

            detekt {
                baseline = file("detekt-baseline.xml")
            }
            """,
            catalogPlugins = listOf("kotlin.serialization"),
        )
        sample.write(
            "src/main/kotlin/sample/Note.kt",
            """
            package sample

            @kotlinx.serialization.Serializable
            class Note(val text: String)

            val noteSerializer = Note.serializer()
            """,
        )

        sample.run("detektBaselineMain")

        assertContains(sample.read("detekt-baseline-main.xml"), "UnresolvedCode:Note.kt")
        assertEquals(TaskOutcome.SUCCESS, sample.run("detektMain").task(":detektMain")?.outcome)
    }

    @Test
    fun `an Android app keeps detekt-baseline-debug xml`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.android-app",
            """
            android {
                namespace = "sample.app"
            }

            detekt {
                baseline = file("detekt-baseline.xml")
            }
            """,
        )
        sample.write("src/main/AndroidManifest.xml", "<manifest />")
        sample.write(
            "src/main/kotlin/sample/AndroidApp.kt",
            """
            package sample

            fun androidText(text: String?): String = text ?: ""
            """,
        )

        sample.run("detektBaselineDebug")

        assertTrue(dir.root.resolve("detekt-baseline-debug.xml").isFile)
        assertContains(sample.read("detekt-baseline-debug.xml"), "AndroidApp.kt")
        assertEquals(TaskOutcome.SUCCESS, sample.run("detektDebug").task(":detektDebug")?.outcome)
    }

    private fun kmpSample(baselinePath: String = "detekt-baseline.xml") =
        SampleBuild(
            dir.root,
            "conventions.kmp-library",
            """
            kotlin {
                android {
                    namespace = "sample.library"
                }
            }

            detekt {
                baseline = file("$baselinePath")
            }
            """,
        )
}
