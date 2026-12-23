package dev.marzahn.conventions.gradle.selection

import dev.marzahn.conventions.gradle.ModuleTestClass
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

class TestRunTest {
    private fun runsTaking(vararg seconds: Int): List<TestRun> = seconds.map { taken ->
        val span = TimeSpan(startMillis = 0, endMillis = taken * 1_000L)
        TestRun(
            span,
            listOf(
                TestClassTime(ModuleTestClass(":data", "sample.StoreTest"), span.duration / 2),
                TestClassTime(ModuleTestClass(":app", "sample.ScreenTest"), span.duration / 4),
            ),
        )
    }

    @Test
    fun `a run takes from the first test's start to the last one's end over all modules, gaps included`() {
        val run = TestRun.of(
            mapOf(
                ModuleTestClass(":data", "StoreTest") to TimeSpan(startMillis = 5_000, endMillis = 7_000),
                ModuleTestClass(":app", "ScreenTest") to TimeSpan(startMillis = 6_000, endMillis = 6_500),
                ModuleTestClass(":app", "PagerTest") to TimeSpan(startMillis = 9_000, endMillis = 12_000),
            ),
        )

        assertEquals(7.seconds, run?.span?.duration)
        assertEquals(
            listOf("PagerTest" to 3.seconds, "StoreTest" to 2.seconds, "ScreenTest" to 0.5.seconds),
            run?.slowestClasses?.map { it.testClass.name to it.time },
        )
    }

    @Test
    fun `a build in which no test ran is no run`() {
        assertNull(TestRun.of(emptyMap()))
    }

    @Test
    fun `below ten runs there is no p90`() {
        assertEquals(
            "Test time: no p90 yet. It needs 10 runs and has 9.",
            describeP90Of(runsTaking(1, 2, 3, 4, 5, 6, 7, 8, 90)),
        )
    }

    @Test
    fun `one slow run in ten doesn't reach the p90, and twenty seconds are still within the limit`() {
        assertEquals(
            "Test time: p90 20.0s over the last 10 runs, within the limit of 20s.",
            describeP90Of(runsTaking(90, 20, 3, 4, 5, 6, 7, 8, 1, 2)),
        )
    }

    @Test
    fun `the verdict fits the time shown`() {
        fun p90OfRunsTaking(millis: Long) =
            describeP90Of(List(10) { TestRun(TimeSpan(startMillis = 0, endMillis = millis), emptyList()) })

        assertContains(p90OfRunsTaking(millis = 20_049), "p90 20.0s over the last 10 runs, within the limit of 20s.")
        assertContains(p90OfRunsTaking(millis = 20_050), "p90 20.1s over the last 10 runs, over the limit of 20s.")
    }

    @Test
    fun `a p90 over the limit names the slowest test classes of that run`() {
        assertEquals(
            """
            Test time: p90 24.0s over the last 11 runs, over the limit of 20s. The slowest test classes of the run at the p90:
              :data: sample.StoreTest 12.0s
              :app: sample.ScreenTest 6.0s
            """.trimIndent(),
            describeP90Of(runsTaking(90, 24, 3, 4, 5, 6, 7, 8, 1, 2, 2)),
        )
    }
}
