package dev.marzahn.conventions.testing.selection

import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit

private const val CLASSES_WORTH_NAMING = 5
private const val RUNS_BEFORE_THE_P90_IS_NOT_THE_SLOWEST_ONE = 10
private val P90_LIMIT = 20.seconds
private val TENTH_OF_A_SECOND = 100.milliseconds

data class TimeSpan(val startMillis: Long, val endMillis: Long) {
    val duration: Duration get() = (endMillis - startMillis).milliseconds
}

data class TestClassSpan(val testClass: ModuleTestClass, val span: TimeSpan)

data class TestClassTime(val testClass: ModuleTestClass, val time: Duration)

data class TestRun(val span: TimeSpan, val slowestClasses: List<TestClassTime>) {
    companion object {
        fun of(spans: Collection<TestClassSpan>): TestRun? {
            if (spans.isEmpty()) return null
            val slowestClasses = spans.groupBy({ it.testClass }, { it.span })
                .map { (testClass, spansOfClass) -> TestClassTime(testClass, spansOfClass.timeWithoutGaps()) }
                .sortedByDescending { it.time }
                .take(CLASSES_WORTH_NAMING)
            return TestRun(
                TimeSpan(spans.minOf { it.span.startMillis }, spans.maxOf { it.span.endMillis }),
                slowestClasses,
            )
        }
    }
}

private fun List<TimeSpan>.timeWithoutGaps(): Duration {
    var countedUntil = Long.MIN_VALUE
    return sortedBy { it.startMillis }.sumOf { (startMillis, endMillis) ->
        val notYetCounted = maxOf(endMillis - maxOf(startMillis, countedUntil), 0L)
        countedUntil = maxOf(countedUntil, endMillis)
        notYetCounted
    }.milliseconds
}

fun describeP90Of(runs: List<TestRun>): String {
    val neededRuns = RUNS_BEFORE_THE_P90_IS_NOT_THE_SLOWEST_ONE
    if (runs.size < neededRuns) return "Test time: no p90 yet. It needs $neededRuns runs and has ${runs.size}."
    val p90Run = runs.runAtTheP90()
    val p90 = p90Run.span.duration.roundedToTenthsOfASecond()
    val verdict = if (p90 > P90_LIMIT) {
        "over the limit of $P90_LIMIT. The slowest test classes of the run at the p90:\n${p90Run.listSlowestClasses()}"
    } else {
        "within the limit of $P90_LIMIT."
    }
    return "Test time: p90 ${p90.inSeconds()} over the last ${runs.size} runs, $verdict"
}

private fun List<TestRun>.runAtTheP90(): TestRun {
    val runsUpToTheP90 = ceil(size * 0.9).toInt()
    return sortedBy { it.span.duration }[runsUpToTheP90 - 1]
}

private fun TestRun.listSlowestClasses(): String =
    slowestClasses.joinToString("\n") { (testClass, time) ->
        "  ${testClass.module}: ${testClass.name} ${time.inSeconds()}"
    }

private fun Duration.roundedToTenthsOfASecond(): Duration = TENTH_OF_A_SECOND * (this / TENTH_OF_A_SECOND).roundToInt()

private fun Duration.inSeconds(): String = toString(DurationUnit.SECONDS, decimals = 1)
