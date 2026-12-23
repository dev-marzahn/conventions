package dev.marzahn.conventions.gradle.selection

import dev.marzahn.conventions.gradle.impact.TestReach
import kotlin.time.Duration

private val NEAREST_FIRST = compareBy<CoveredTest, Int?>(nullsLast()) { it.distance }
    .thenBy { it.test.module }
    .thenBy { it.test.testClass }

internal data class CoveredTest(val test: ModuleTest, val distance: Int?, val duration: Duration)

internal fun TestReach.distanceTo(reaches: Set<Reach>): Int? =
    reaches.filterIsInstance<Reach.CompiledSource>().mapNotNull { distanceBySourceFile[it.name] }.minOrNull()

internal fun List<CoveredTest>.leftOutBy(budget: Duration): Set<ModuleTest> {
    val (changed, reached) = partition { it.distance == 0 }
    val nearestFirst = reached.sortedWith(NEAREST_FIRST)
    val spentOnChanged = changed.fold(Duration.ZERO) { spent, test -> spent + test.duration }
    val spentBeforeEach = nearestFirst.runningFold(spentOnChanged) { spent, test -> spent + test.duration }
    return nearestFirst.zip(spentBeforeEach)
        .dropWhile { (_, spent) -> spent < budget }
        .mapTo(mutableSetOf()) { (covered, _) -> covered.test }
}
