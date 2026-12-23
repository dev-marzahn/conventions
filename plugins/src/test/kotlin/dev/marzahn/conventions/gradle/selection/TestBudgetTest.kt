package dev.marzahn.conventions.gradle.selection

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class TestBudgetTest {
    private fun covered(module: String, testClass: String, distance: Int?, seconds: Int = 1) =
        CoveredTest(ModuleTest(module, testClass), distance, seconds.seconds)

    private fun leftOut(budget: Duration, vararg tests: CoveredTest): Set<String> =
        tests.toList().leftOutBy(budget).mapTo(mutableSetOf()) { it.testClass }

    @Test
    fun `a changed test class runs whatever the budget, and what it takes is spent`() {
        val tests = arrayOf(
            covered(":app", "Direct", distance = 1),
            covered(":app", "Changed", distance = 0, seconds = 5),
            covered(":data", "AlsoChanged", distance = 0, seconds = 5),
        )

        assertEquals(setOf("Direct"), leftOut(Duration.ZERO, *tests))
        assertEquals(setOf("Direct"), leftOut(10.seconds, *tests))
        assertEquals(emptySet(), leftOut(11.seconds, *tests))
    }

    @Test
    fun `the nearest tests of all modules run until the budget is spent, those without a distance last`() {
        val tests = arrayOf(
            covered(":app", "NoDistance", distance = null),
            covered(":app", "Far", distance = 3),
            covered(":app", "Near", distance = 2),
            covered(":data", "Direct", distance = 1),
            covered(":data", "NearToo", distance = 2),
        )
        val nearestFirst = listOf("Direct", "Near", "NearToo", "Far", "NoDistance")

        nearestFirst.indices.forEach { count ->
            val expected = nearestFirst.drop(count).toSet()
            assertEquals(expected, leftOut(count.seconds, *tests))
            assertEquals(expected, leftOut(count.seconds, *tests.reversedArray()))
        }
    }

    @Test
    fun `a test longer than the whole budget doesn't keep every test from running`() {
        val tests = arrayOf(
            covered(":app", "Long", distance = 1, seconds = 30),
            covered(":app", "Next", distance = 2),
        )

        assertEquals(setOf("Next"), leftOut(20.seconds, *tests))
    }
}
