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
}
