package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class TestTiersTest {
    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun `a heavy-tagged test runs in heavyTest and check, not in fastCheck`() {
        val sample = SampleBuild(dir.root, "conventions.kotlin-jvm", "")
        sample.write(
            "src/test/kotlin/sample/TierTest.kt",
            """
            package sample

            import kotlin.test.Test
            import org.junit.jupiter.api.Tag

            class TierTest {
                @Test
                fun quick() = Unit

                @Tag("heavy")
                @Test
                fun slow() = Unit
            }
            """,
        )

        val fastCheck = sample.run("fastCheck")

        assertEquals(setOf("quick"), sample.testsRunBy("fastTest"))
        assertNull(fastCheck.task(":heavyTest"))
        assertNull(fastCheck.task(":test"))

        sample.run("heavyTest", "check")

        assertEquals(setOf("slow"), sample.testsRunBy("heavyTest"))
        assertEquals(setOf("quick", "slow"), sample.testsRunBy("test"))
    }

    @Test
    fun `a JUnit 4 test runs in fastTest, and one in the heavy category only in heavyTest`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.kotlin-jvm",
            """
            dependencies {
                testImplementation("junit:junit:4.13.2")
            }
            """,
        )
        sample.write("src/test/kotlin/sample/LegacyTest.kt", JUNIT4_TEST)

        sample.run("fastTest", "heavyTest")

        assertEquals(setOf("legacyQuick"), sample.testsRunBy("fastTest"))
        assertEquals(setOf("legacySlow"), sample.testsRunBy("heavyTest"))
    }

    @Test
    fun `an Android app's JUnit 4 tests run in the tiers`() {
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
        sample.write("src/test/kotlin/sample/LegacyTest.kt", JUNIT4_TEST)

        sample.run("fastTest", "heavyTest")

        assertEquals(setOf("legacyQuick"), sample.testsRunBy("fastTest"))
        assertEquals(setOf("legacySlow"), sample.testsRunBy("heavyTest"))
    }

    private companion object {
        const val JUNIT4_TEST = """
            package sample

            import dev.marzahn.conventions.testing.Heavy
            import org.junit.Test
            import org.junit.experimental.categories.Category

            class LegacyTest {
                @Test
                fun legacyQuick() = Unit

                @Category(Heavy::class)
                @Test
                fun legacySlow() = Unit
            }
            """
    }
}
