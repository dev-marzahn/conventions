package dev.marzahn.conventions.rules

import com.google.common.truth.Truth
import kotlin.test.Asserter
import kotlin.test.Test
import kotlin.test.assertEquals
import org.assertj.core.api.Assertions
import org.junit.Assert
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class MeasuredTimeAssertionTest {
    @get:Rule val project = TemporaryFolder()

    @Test
    fun `a time from a measuring function is reported`() = assertAllReported("""
        val took = measureTime { work() }
        assertTrue(took < 5.seconds)
        assertTrue(measureTime { work() } < 5.seconds)
        assertTrue(kotlin.system.measureNanoTime { work() } < 5_000)
        assertTrue(5_000 > measureTimeMillis { work() })
        assertTrue(measureTime { work() }.inWholeMilliseconds < 5_000)
        assertTrue(TimeSource.Monotonic.measureTime { work() } < 5.seconds)
        val (result, timed) = measureTimedValue { work() }
        assertTrue(timed < 5.seconds, "took " + result)
        val whole = measureTimedValue { work() }
        assertTrue(whole.duration < 5.seconds)
        val (_, taken) = whole
        assertTrue(taken < 5.seconds)
    """)

    @Test
    fun `the elapsed time of a monotonic mark is reported`() = assertAllReported("""
        val started = TimeSource.Monotonic.markNow()
        assertTrue(started.elapsedNow() < 2.seconds)
        val elapsed = started.elapsedNow()
        assertTrue(elapsed < 1.seconds)
        val declared: TimeMark = TimeSource.Monotonic.markNow()
        assertTrue(declared.elapsedNow() < 2.seconds)
        val source = TimeSource.Monotonic
        val fromSource = source.markNow()
        assertTrue(fromSource.elapsedNow() < 2.seconds)
        assertTrue(TimeSource.Monotonic.markNow() - started < 2.seconds)
        assertTrue(engine.startedAt.elapsedNow() < 2.seconds)
    """)

    @Test
    fun `the difference of two clock readings is reported`() = assertAllReported("""
        val before = System.nanoTime()
        val elapsedNanos = System.nanoTime() - before
        assertTrue(elapsedNanos >= 1_000)
        assertTrue(System.nanoTime() - before < 5_000)
        assertTrue((System.nanoTime() - before) / 1_000_000 < 5)
        val beforeMillis = System.nanoTime() / 1_000_000
        assertTrue(System.nanoTime() / 1_000_000 - beforeMillis < 5)
        val wall = System.currentTimeMillis()
        val after = System.currentTimeMillis()
        assertTrue((after - wall).milliseconds < 5.seconds)
        val uptime = SystemClock.uptimeMillis()
        assertTrue(SystemClock.uptimeMillis() - uptime < 5_000)
        val realtime = SystemClock.elapsedRealtime()
        assertTrue(SystemClock.elapsedRealtime() - realtime < 5_000)
        val realtimeNanos = SystemClock.elapsedRealtimeNanos()
        assertTrue(SystemClock.elapsedRealtimeNanos() - realtimeNanos < 5_000)
        val uptimeNanos = SystemClock.uptimeNanos()
        assertTrue(SystemClock.uptimeNanos() - uptimeNanos < 5_000)
        val threadTime = SystemClock.currentThreadTimeMillis()
        assertTrue(SystemClock.currentThreadTimeMillis() - threadTime < 5_000)
        val deadline = before + 5_000
        assertTrue(deadline - System.nanoTime() > 0)
    """)

    @Test
    fun `a clock reading minus itself is silent`() = assertSilent("""
        val now = System.currentTimeMillis()
        val expires = now + 5_000
        assertEquals(5_000L, expires - now)
        assertEquals(5_000L, expires.minus(now))
        val mark = TimeSource.Monotonic.markNow()
        val deadline = mark + 5.seconds
        assertEquals(5.seconds, deadline - mark)
    """)

    @Test
    fun `a destructured duration is reported by the property or component it reads`() = assertAllReported("""
        (val took = duration) = measureTimedValue { work() }
        assertTrue(took < 5.seconds)
        (val spent = duration, val result = value) = measureTimedValue { work() }
        assertTrue(spent < 5.seconds)
        assertEquals(1, result)
        val [first, second] = measureTimedValue { work() }
        assertTrue(second < 5.seconds)
        assertEquals(1, first)
        assertTrue(measureTimedValue { work() }.component2() < 5.seconds)
    """)

    @Test
    fun `a time through a scope function is reported by what the function returns`() = assertAllReported("""
        val took = measureTime { work() }.also { println(it) }
        assertTrue(took < 5.seconds)
        assertTrue(System.nanoTime().let { s -> work(); System.nanoTime() - s } < 5)
        assertTrue(took.let { it.inWholeMilliseconds } < 5)
        assertTrue(run { work(); took } < 5.seconds)
        assertEquals(1, took.let { println(it); work() })
        measureTimedValue { work() }.let { (result, spent) ->
        assertTrue(spent < 5.seconds)
        assertEquals(1, result)
        }
    """)

    @Test
    fun `an operator called by name is reported`() = assertAllReported("""
        val started = System.nanoTime()
        val took = measureTime { work() }
        assertTrue(System.nanoTime().minus(started) < 5)
        assertTrue(5.seconds.compareTo(took) > 0)
        assertTrue((1.seconds..5.seconds).contains(took))
        assertTrue(5.seconds in took..9.seconds)
        assertTrue(5_000 in took.inWholeMilliseconds..9_000)
    """)

    @Test
    fun `a time assigned later or in a branch is reported`() = assertAllReported("""
        val took: Duration
        try {
            took = measureTime { work() }
        } finally {
            work()
        }
        assertTrue(took < 5.seconds)
        val ready = work() == 1
        assertTrue(if (ready) took < 5.seconds else false)
        assertTrue(when { ready -> { work(); took < 5.seconds } else -> false })
        assertTrue(try { took < 5.seconds } catch (_: Exception) { false })
        assertTrue { return@assertTrue took < 5.seconds }
        assertTrue { if (ready) return@assertTrue took < 5.seconds; true }
        val untimed: Int
        untimed = work()
        assertEquals(1, untimed)
    """)

    @Test
    fun `every assertion form is reported`() = assertAllReported("""
        val took = measureTime { work() }
        val millis = took.inWholeMilliseconds
        val quick = took < 5.seconds
        assertTrue(quick)
        assertFalse(!quick)
        assertTrue(work() == 1 && took < 5.seconds)
        assertTrue(took in 1.seconds..5.seconds)
        assertTrue { took < 5.seconds }
        same(5.seconds, took)
        kotlin.test.assertEquals(actual = took, expected = 5.seconds)
        org.junit.Assert.assertTrue("slow", quick)
        org.junit.Assert.assertEquals(5L, millis)
        org.junit.jupiter.api.Assertions.assertTrue(quick)
        org.assertj.core.api.Assertions.assertThat(millis).isLessThan(5_000L)
        org.assertj.core.api.Assertions.assertThat(5_000L).isGreaterThan(millis)
        org.assertj.core.api.Assertions.assertThat(millis).describedAs("time").isLessThan(5_000L)
        org.assertj.core.api.Assertions.assertThat(java.time.Duration.ofSeconds(5)).hasMillis(millis)
        com.google.common.truth.Truth.assertThat(millis).isLessThan(5_000L)
        com.google.common.truth.Truth.assertWithMessage("time").that(millis).isLessThan(5_000L)
        com.google.common.truth.Truth.assertThat(5_000L).isGreaterThan(millis)
        assert(quick)
        check(took < 5.seconds) { "slow" }
        require(took < 5.seconds)
    """, assertion = Regex("""^(?!val )"""))

    @Test
    fun `virtual time and time sources of unknown kind are silent`() = assertSilent("""
        val time = TestTimeSource()
        val started = time.markNow()
        val unknown = source.markNow()
        val hidden: TimeSource = time
        assertTrue(started.elapsedNow() < 1.seconds)
        assertTrue(time.measureTime { work() } < 1.seconds)
        assertTrue(time.measureTimedValue { work() }.duration < 1.seconds)
        assertTrue(unknown.elapsedNow() < 1.seconds)
        assertTrue(hidden.markNow().elapsedNow() < 1.seconds)
        assertTrue(source.measureTime { work() } < 1.seconds)
        assertTrue(mark.elapsedNow() < 1.seconds)
    """)

    @Test
    fun `a time that is only logged or named in the message is silent`() = assertSilent("""
        val (result, took) = measureTimedValue { work() }
        println("took " + took)
        println(took)
        assertEquals(1, result, "took " + took)
        assertEquals(1, result, took.toString())
        assertEquals(1, measureTimedValue { work() }.value)
        check(result == 1) { "took " + took }
        org.junit.Assert.assertTrue("took " + took, result == 1)
        org.assertj.core.api.Assertions.assertThat(result).describedAs("took %s", took).isEqualTo(1)
        org.assertj.core.api.Assertions.assertThat(result).withFailMessage("took %s", took).isEqualTo(1)
        org.assertj.core.api.Assertions.assertThat(result).overridingErrorMessage("took %s", took).isEqualTo(1)
        org.assertj.core.api.Assertions.assertThat(result).`as`("took %s", took).isEqualTo(1)
        com.google.common.truth.Truth.assertWithMessage("took %s", took).that(result).isEqualTo(1)
        com.google.common.truth.Truth.assertWithMessage("run").withMessage("took %s", took).that(result).isEqualTo(1)
    """)

    @Test
    fun `a time that only names the failure of a custom assertion is silent`() = assertSilent("""
        val took = measureTime { work() }
        class RunSubject(metadata: FailureMetadata, private val result: Int) : Subject(metadata, result) {
            fun succeeded() {
                check("after(%s)", took).that(result).isEqualTo(1)
                if (result == 2) failWithActual("took", took)
                if (result == 3) failWithActual(Fact.fact("took", took), Fact.simpleFact("took " + took))
                if (result == 4) failWithoutActual(Fact.fact("took", took))
            }
        }
        class RunAssert(result: Int) : AbstractAssert<RunAssert, Int>(result, RunAssert::class.java) {
            fun succeeded() {
                if (actual == 2) failWithMessage("took %s", took)
                if (actual == 3) throw failure("took %s", took)
            }
        }
    """)

    @Test
    fun `an instant compared to an instant is silent`() = assertSilent("""
        val before = System.currentTimeMillis()
        val twoDaysAgo = System.currentTimeMillis() - 172_800_000
        val restored = before + (SystemClock.elapsedRealtime() - SystemClock.elapsedRealtime())
        assertTrue(before <= System.currentTimeMillis())
        assertTrue(twoDaysAgo < before)
        assertEquals(before, restored)
        assertTrue(startedAt <= Clock.System.now())
        assertTrue(TimeSource.Monotonic.markNow() < TimeSource.Monotonic.markNow() + 5.seconds)
    """)

    @Test
    fun `a duration from the code under test is silent`() = assertSilent("""
        val (value, took) = engine.run()
        assertTrue(took < 5.seconds)
        assertTrue(engine.run().duration < 5.seconds)
        assertTrue(engine.lastRun < 5.seconds)
        assertEquals(1, value)
        assertTrue(engine.elapsedNow() < 5.seconds)
    """)

    @Test
    fun `a time that passes through a collection or a helper is silent`() = assertSilent("""
        val took = measureTime { work() }
        val samples = listOf(took)
        val more = samples + took
        assertTrue(samples.max() < 5.seconds)
        assertEquals(2, more.size)
        assertTrue(samples.contains(took))
        assertTrue(took in samples)
        assertTrue(took !in setOf(5.seconds))
        assertTrue(took in arrayOf(took))
        assertTrue(java.util.ArrayDeque(samples).contains(took))
        assertTrue(took.isQuick())
        assertTrue(isQuick(took))
        assertTrue(took isUnder 5.seconds)
        assertTrue(took in Limits)
        assertTrue(Limits.contains(took))
    """)

    @Test
    fun `main sources and lookalike functions are silent`() {
        project.source("main", "Startup", clockTest("check(measureTime { work() } < 5.seconds)"))
        project.source("test", "Lookalike", """
            package other
            fun measureTime(block: () -> Unit): Long = 1L.also { block() }
            fun lookalike() = check(measureTime { } < 5)
        """)
        assertEquals(emptyList(), findings())
    }

    private fun assertAllReported(body: String, assertion: Regex = Regex("""^assertTrue""")) {
        project.source("test", "ClockTest", clockTest(body))
        val assertions = body.trimIndent().lines().filter { it.isNotBlank() && assertion.containsMatchIn(it) }
        assertEquals(assertions, findings())
    }

    private fun assertSilent(body: String) {
        project.source("test", "ClockTest", clockTest(body))
        assertEquals(emptyList(), findings())
    }

    private fun findings(): List<String> {
        androidAndJupiter()
        return project.findings(
            "MeasuredTimeAssertion",
            Asserter::class.java,
            Assert::class.java,
            Assertions::class.java,
            Truth::class.java,
        )
    }

    private fun androidAndJupiter() {
        project.source("main", "SystemClock", """
            package android.os
            object SystemClock {
                fun uptimeMillis() = 1L
                fun uptimeNanos() = 1L
                fun elapsedRealtime() = 1L
                fun elapsedRealtimeNanos() = 1L
                fun currentThreadTimeMillis() = 1L
            }
        """)
        project.source("main", "Assertions", """
            package org.junit.jupiter.api
            object Assertions {
                fun assertTrue(condition: Boolean) = Unit
            }
        """)
    }

    private fun clockTest(body: String) = """
import android.os.SystemClock
import com.google.common.truth.Fact
import com.google.common.truth.FailureMetadata
import com.google.common.truth.Subject
import kotlin.system.measureTimeMillis
import kotlin.test.assertEquals
import kotlin.test.assertEquals as same
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TestTimeSource
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.time.TimedValue
import kotlin.time.measureTime
import kotlin.time.measureTimedValue
import org.assertj.core.api.AbstractAssert

interface Engine {
    val startedAt: TimeSource.Monotonic.ValueTimeMark
    val lastRun: Duration
    fun run(): TimedValue<Int>
    fun elapsedNow(): Duration
}

fun work() = 1
fun Duration.isQuick() = this < 5.seconds
fun isQuick(took: Duration) = took < 5.seconds
infix fun Duration.isUnder(limit: Duration) = this < limit
object Limits {
    operator fun contains(took: Duration) = took < 5.seconds
}

fun behaves(engine: Engine, source: TimeSource, mark: TimeMark, startedAt: Instant) {
${body.trimIndent()}
}
"""
}
