package dev.marzahn.conventions.rules

import com.google.common.truth.Truth
import kotlin.test.Asserter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import org.assertj.core.api.Assertions
import org.junit.Assert
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class RealTimeWaitTest {
    @get:Rule val project = TemporaryFolder()

    @Test
    fun `a sleep is reported wherever it runs`() = assertAllReported("""
        fun waits() {
            Thread.sleep(100)
            TimeUnit.MILLISECONDS.sleep(100)
            SystemClock.sleep(100)
            nap(100)
            repeat(2) { Thread.sleep(50) }
        }
        fun inVirtualTime() = runTest { Thread.sleep(100) }
        suspend fun helper() = Thread.sleep(100)
    """, Regex("""sleep\(|nap\("""))

    @Test
    fun `a delay in real time is reported`() = assertAllReported("""
        fun blocking(scope: CoroutineScope) = runBlocking {
            delay(100)
            pause(101)
            kotlinx.coroutines.time.delay(java.time.Duration.ofMillis(102))
            launch { delay(103) }
            this.launch { delay(104) }
            withContext(Dispatchers.Main) { delay(105) }
            coroutineScope { repeat(3) { delay(106) } }
            100.let { delay(it.toLong()) }
            onPage { delay(107) }
            suspend fun local() = delay(108)
            local()
        }
        fun aliased() = blockingRun { delay(109) }
        fun onMain() = runBlocking(Dispatchers.Main) { delay(110) }
        fun nested() = runTest { runBlocking { delay(111) } }
    """, Regex("""delay\(\w+(\.|\))|pause\("""))

    @Test
    fun `a delay on a real dispatcher is reported inside runTest`() = assertAllReported("""
        private val io = Dispatchers.IO
        fun switches() = runTest {
            withContext(Dispatchers.Default) { delay(100) }
            withContext(context = CoroutineName("x") + Dispatchers.IO) { delay(101) }
            withContext(io) { delay(102) }
            withContext(Dispatchers.Default.limitedParallelism(1)) { delay(103) }
            withContext(Dispatchers.Unconfined) { delay(104) }
            withContext(newSingleThreadContext("x")) { delay(105) }
            launch(Dispatchers.Default) { delay(106) }
            CoroutineScope(Dispatchers.Default).launch { delay(107) }
            GlobalScope.launch { delay(108) }
            withContext(Dispatchers.Default) { withContext(NonCancellable) { delay(109) } }
            CoroutineScope(Job()).launch { delay(111) }
            val context = SupervisorJob() + CoroutineName("x")
            val scope = CoroutineScope(context)
            scope.launch(CoroutineName("y")) { delay(112) }
            CoroutineScope(EmptyCoroutineContext).launch { delay(113) }
        }
        suspend fun helper() = withContext(Dispatchers.Default) { delay(110) }
    """, Regex("""delay\("""))

    @Test
    fun `a delay on a dispatcher the test can't name is silent`() = assertSilent("""
        fun unknown(context: CoroutineContext, dispatcher: CoroutineDispatcher) = runTest {
            CoroutineScope(context).launch { delay(100) }
            CoroutineScope(context + Job()).launch { delay(100) }
            CoroutineScope(coroutineContext).launch { delay(100) }
            CoroutineScope(Dispatchers.Main).launch { delay(100) }
            CoroutineScope(Job()).launch(dispatcher) { delay(100) }
        }
    """)

    @Test
    fun `virtual time is silent`() = assertSilent("""
        fun virtual(done: Flow<Int>, scope: CoroutineScope) = runTest {
            delay(100)
            launch { delay(100) }
            backgroundScope.launch { delay(100) }
            withContext(StandardTestDispatcher(testScheduler)) { delay(100) }
            withContext(Dispatchers.Main) { delay(100) }
            assertNull(withTimeoutOrNull(100) { done.first() })
            withTimeoutOrNull(100) { done.first() }
            withTimeout(100) { while (ready() == 0) yield() }
            withTimeout(100) { while (ready() == 0) delay(10) }
            withContext(Dispatchers.Default) { withContext(StandardTestDispatcher(testScheduler)) { delay(100) } }
        }
        fun ownScope() = TestScope().runTest { delay(100) }
        fun testDispatcher() = runBlocking(StandardTestDispatcher()) { delay(100) }
    """)

    @Test
    fun `a wait whose clock the caller decides is silent`() = assertSilent("""
        suspend fun helper(done: Flow<Int>) {
            delay(100)
            withTimeoutOrNull(100) { done.first() }
            withTimeout(100) { while (ready() == 0) yield() }
        }
        class Fake {
            suspend fun load() = delay(100)
        }
        fun registered(scope: CoroutineScope) = runBlocking {
            onLaunch { delay(100) }
            scope.launch { delay(100) }
            object : Loader { override suspend fun load() = delay(100) }
        }
    """)

    @Test
    fun `a quiet window is reported when its result is expected to be null`() = assertAllReported("""
        fun window(done: Flow<Int>) = runBlocking {
            assertNull(withTimeoutOrNull(100) { done.first() })
            nothing(withTimeoutOrNull(101) { done.first() }, "message")
            assertNull(quiet(102) { done.first() })
            assertEquals(null, withTimeoutOrNull(103) { done.first() })
            assertTrue(withTimeoutOrNull(104) { done.first() } == null)
            assertFalse(withTimeoutOrNull(105) { done.first() } != null)
            assertTrue(!(withTimeoutOrNull(106) { done.first() } != null))
            assertTrue(null === withTimeoutOrNull(107) { done.first() } && ready() == 1)
            assertTrue { withTimeoutOrNull(108) { done.first() } == null }
            assertTrue { return@assertTrue withTimeoutOrNull(109) { done.first() } == null }
            check(withTimeoutOrNull(110) { done.first() } == null) { "message" }
            assertFalse(withTimeoutOrNull(111) { done.first(); true } ?: false)
            org.junit.Assert.assertNull("message", withTimeoutOrNull(112) { done.first() })
            org.assertj.core.api.Assertions.assertThat(withTimeoutOrNull(113) { done.first() }).isNull()
            org.assertj.core.api.Assertions.assertThat(withTimeoutOrNull(114) { 1 }).describedAs("x").isEqualTo(null)
            com.google.common.truth.Truth.assertThat(withTimeoutOrNull(115) { done.first() }).isNull()
            com.google.common.truth.Truth.assertWithMessage("x").that(withTimeoutOrNull(116) { 1 }).isNull()
            assertNull(kotlinx.coroutines.time.withTimeoutOrNull(java.time.Duration.ofMillis(117)) { done.first() })
            assertNull(withContext(Dispatchers.Default) { withTimeoutOrNull(118) { done.first() } })
            Unit
        }
    """, Regex("""OrNull\(|quiet\("""))

    @Test
    fun `a quiet window is reported when its result is thrown away`() = assertAllReported("""
        fun window(done: Flow<Int>) = runBlocking {
            withTimeoutOrNull(100) { done.first() }
            if (ready() == 1) withTimeoutOrNull(101) { done.first() }
            for (i in 1..2) withTimeoutOrNull(102) { done.first() }
            try { withTimeoutOrNull(103) { done.first() } } finally { ready() }
            withContext(Dispatchers.Default) { withTimeoutOrNull(104) { done.first() } }
            withTimeoutOrNull(105) { delay(1_000) }
            Unit
        }
        fun last(done: Flow<Int>): Unit = runBlocking { withTimeoutOrNull(106) { done.first() } }
        fun switched(done: Flow<Int>) = runTest {
            withContext(Dispatchers.Default) { withTimeoutOrNull(107) { done.first() } }
        }
    """, Regex("""OrNull\("""))

    @Test
    fun `a quiet window is reported through values, branches, scope functions and helpers`() = assertAllReported("""
        fun window(done: Flow<Int>) {
            val direct = runBlocking { withTimeoutOrNull(100) { done.first() } }
            assertNull(direct)
            val isQuiet = runBlocking { withTimeoutOrNull(101) { done.first() } } == null
            assertTrue(isQuiet)
            val later: Int?
            later = runBlocking { return@runBlocking withTimeoutOrNull(102) { done.first() } }
            assertNull(later)
            val branch = if (ready() == 1) runBlocking { withTimeoutOrNull(103) { done.first() } } else null
            assertNull(branch)
            val chosen = when (ready()) { 1 -> runBlocking { withTimeoutOrNull(104) { done.first() } } else -> null }
            assertNull(chosen)
            runBlocking { withTimeoutOrNull(105) { done.first() } }.let { assertNull(it) }
            runBlocking { withTimeoutOrNull(106) { done.first() } }.also { got -> assertNull(got) }
            assertNull(runBlocking { withTimeoutOrNull(107) { done.first() } }.also { println(it) })
            assertNull(run { runBlocking { withTimeoutOrNull(108) { done.first() } } })
            val unexpected = runBlocking { withTimeoutOrNull(109) { done.first() } }
            if (unexpected != null) fail("got " + unexpected)
            runBlocking { withTimeoutOrNull(110) { done.first() } }?.let { fail("got " + it) }
            assertNull(next(done))
            assertNotNull(next(done))
            assertFalse(shown(done))
        }
        private fun next(done: Flow<Int>) = runBlocking { withTimeoutOrNull(111) { done.first() } }
        private fun shown(done: Flow<Int>): Boolean {
            return runBlocking { withTimeoutOrNull(112) { done.first() } != null }
        }
    """, Regex("""OrNull\("""))

    @Test
    fun `a quiet window is reported through receivers, exits and deferred results`() = assertAllReported("""
        fun window(done: Flow<Int>) = runBlocking {
            withTimeoutOrNull(100) { done.first() }.run { assertNull(this) }
            withTimeoutOrNull(101) { done.first() }.apply { assertNull(this) }
            with(withTimeoutOrNull(102) { done.first() }) { assertNull(this) }
            val chosen = withTimeoutOrNull(103) { done.first() }
            when (chosen) { null -> Unit; else -> fail("got") }
            when (withTimeoutOrNull(104) { done.first() }) { null -> println(); else -> { fail("got") } }
            when { withTimeoutOrNull(105) { done.first() } == null -> Unit; else -> fail("got") }
            when { withTimeoutOrNull(106) { done.first() } != null -> fail("got") }
            val later = async { withTimeoutOrNull(107) { done.first() } }
            assertNull(later.await())
            assertNull(async { withTimeoutOrNull(108) { done.first() } }.await())
            Unit
        }
        fun left(done: Flow<Int>) = runBlocking {
            val got = withTimeoutOrNull(109) { done.first() }
            if (got == null) return@runBlocking
            fail("got " + got)
        }
        fun leftByElvis(done: Flow<Int>) = runBlocking {
            val got = withTimeoutOrNull(110) { done.first() } ?: return@runBlocking
            fail("got " + got)
        }
    """, Regex("""OrNull\("""))

    @Test
    fun `a timeout that fails or skips the test is silent`() = assertSilent("""
        fun signals(done: Flow<Int>) = runBlocking {
            withTimeoutOrNull(100) { done.first() }.run { assertNotNull(this) }
            with(withTimeoutOrNull(100) { done.first() }) { assertEquals(1, this) }
            when (withTimeoutOrNull(100) { done.first() }) { null -> fail("late"); else -> Unit }
            when (withTimeoutOrNull(100) { done.first() }) { null -> println(); 1 -> println(); else -> fail("got") }
            when { withTimeoutOrNull(100) { done.first() } == null -> fail("late"); else -> Unit }
            val later = async { withTimeoutOrNull(100) { done.first() } }
            assertNotNull(later.await())
            val got = withTimeoutOrNull(100) { done.first() }
            if (got == null) return@runBlocking
            assertEquals(1, got)
        }
    """)

    @Test
    fun `a timeout around a wait for a signal is silent`() = assertSilent("""
        fun signals(done: Flow<Int>, latch: CountDownLatch, future: Future<Int>) = runBlocking {
            withTimeout(5.seconds) { done.first { it == 1 } }
            assertTrue(latch.await(5, TimeUnit.SECONDS))
            assertEquals(1, future.get(5, TimeUnit.SECONDS))
            assertEquals(1, withTimeoutOrNull(100) { done.first() })
            assertNotNull(withTimeoutOrNull(100) { done.first() })
            assertTrue(withTimeoutOrNull(100) { done.first() } != null)
            assertFalse(withTimeoutOrNull(100) { done.first() } == null)
            assertTrue(withTimeoutOrNull(100) { done.first(); true } == true)
            assertTrue(withTimeoutOrNull(100) { done.first(); true } ?: false)
            withTimeoutOrNull(100) { done.first() } ?: error("message")
            withTimeoutOrNull(100) { done.first() }.also { assertNotNull(it) }
            withTimeoutOrNull(100) { done.first() }?.let { assertEquals(1, it) }
            val reached = withContext(Dispatchers.Default) { withTimeoutOrNull(100) { done.first() } }
            if (reached == null) fail("message")
            val got = withTimeoutOrNull(100) { done.first() }
            if (got != null) println(got) else fail("message")
            var retried: Int? = null
            retried = retried ?: withTimeoutOrNull(100) { done.first() }
            assertEquals(1, retried)
            withTimeout(5.seconds) {
                while (ready() == 0) {
                    done.first()
                    yield()
                }
            }
            withTimeout(5.seconds) { while (ready() == 0) done.first() }
            compose.waitUntil(5_000) { ready() == 1 }
        }
    """)

    @Test
    fun `a polling loop in a real timeout is reported once`() = assertAllReported("""
        fun polls(watch: Watch) = runBlocking {
            withTimeout(30.seconds) {
                while (!watch.isDone()) {
                    watch.sample()
                    yield()
                }
            }
            withTimeout(30.seconds) { while (ready() == 0) yield() }
            limit(30.seconds) { while (ready() == 0) yield() }
            withTimeout(30.seconds) { while (ready() == 0) delay(10) }
            withTimeout(30.seconds) { while (ready() == 0) Thread.sleep(10) }
            withTimeout(30.seconds) { while (ready() == 0) Thread.yield() }
            withTimeoutOrNull(30.seconds) { while (ready() == 0) delay(10) } ?: error("message")
            withTimeout(30.seconds) { while (loadedState() == 0) delay(10) }
            withTimeout(30.seconds) {
                while (true) {
                    if (withContext(Dispatchers.Main) { ready() == 1 }) break
                    delay(10)
                }
                do { while (ready() == 0) yield() } while (ready() == 0)
            }
            withTimeout(30.seconds) { while (ready() < 3) { repeat(2) { yield() } } }
            withTimeout(30.seconds) { launch { while (ready() == 0) yield() } }
        }
        fun switched() = runTest {
            withContext(Dispatchers.Default) { withTimeout(30.seconds) { while (ready() == 0) yield() } }
        }
    """, Regex("""while \((?!ready\(\) == 0\)$)|do \{"""))

    @Test
    fun `a loop on a real deadline is reported once`() = assertAllReported("""
        class Patience { val startedAt = TimeSource.Monotonic.markNow() }
        fun deadlines(thread: Thread, timeout: Duration, patience: Patience) {
            val mark = TimeSource.Monotonic.markNow() + timeout
            while (thread.isAlive && !mark.hasPassedNow()) Thread.yield()
            while (mark.hasNotPassedNow()) Thread.sleep(10)
            while (TimeSource.Monotonic.markNow() < mark) Thread.sleep(10)
            while (patience.startedAt.elapsedNow() < timeout) Thread.sleep(10)
            val nanos = System.nanoTime() + 5_000
            while (System.nanoTime() < nanos) { ready() }
            while (nanos - System.nanoTime() > 0) { ready() }
            var now = System.nanoTime()
            while (now < nanos) { now = System.nanoTime() }
            val uptime = SystemClock.uptimeMillis() + 5_000
            while (SystemClock.uptimeMillis() < uptime) { if (ready() == 1) return; Thread.sleep(10) }
            do { Thread.sleep(10) } while (System.currentTimeMillis() < nanos)
        }
        fun guards(timeout: Duration): Boolean {
            val mark = TimeSource.Monotonic.markNow() + timeout
            while (ready() == 0) { if (mark.hasPassedNow()) return false; Thread.sleep(10) }
            while (ready() == 0) { check(!mark.hasPassedNow()) { "message" }; Thread.sleep(10) }
            while (ready() == 0) { if (mark.hasPassedNow()) error("message"); Thread.yield() }
            while (ready() == 0) { val late = mark.hasPassedNow(); if (late) break; Thread.yield() }
            return true
        }
    """, Regex("""^(while|do) """))

    @Test
    fun `a loop on a wall clock deadline is reported once`() = assertAllReported("""
        fun deadlines(deadline: kotlin.time.Instant, javaDeadline: java.time.Instant) {
            while (kotlin.time.Clock.System.now() < deadline) { ready() }
            while (kotlinx.datetime.Clock.System.now() < deadline) { ready() }
            while (java.time.Instant.now().isBefore(javaDeadline)) { ready() }
            while (java.time.Instant.now() < javaDeadline) { ready() }
            var now = kotlin.time.Clock.System.now()
            while (now < deadline) { now = kotlin.time.Clock.System.now() }
            while (ready() == 0) { if (kotlin.time.Clock.System.now() > deadline) break; Thread.yield() }
            while (ready() == 0) { val late = java.time.Instant.now() > javaDeadline; if (late) break; Thread.yield() }
            while (ready() == 0) { check(kotlin.time.Clock.System.now() < deadline); Thread.yield() }
        }
    """, Regex("""^while """))

    @Test
    fun `a wall clock the test sets or only passes on is silent`() = assertSilent("""
        fun fakes(clock: kotlin.time.Clock, fixed: java.time.Clock, deadline: java.time.Instant) = runTest {
            while (clock.now().toEpochMilliseconds() < 100) { ready() }
            while (java.time.Instant.now(fixed) < deadline) { ready() }
            var samples = listOf<Long>()
            while (samples.size < 5) { samples += System.nanoTime() }
            while (true) {
                val names = listOf(kotlin.time.Clock.System.now().toString())
                if (names.size > ready()) break
                delay(10)
            }
        }
    """)

    @Test
    fun `a loop answers only for its own checks and pauses, not for a nested loop's`() = assertAllReported("""
        fun nested(timeout: Duration): Boolean {
            var tries = 0
            while (tries < 3) {
                tries++
                val mark = TimeSource.Monotonic.markNow() + timeout
                while (ready() == 0) { if (mark.hasPassedNow()) break; Thread.yield() }
                while (ready() == 1) { if (mark.hasPassedNow()) return false; Thread.yield() }
                Thread.yield()
            }
            rounds@ while (tries++ < 6) {
                val mark = TimeSource.Monotonic.markNow() + timeout
                while (ready() == 2) { if (mark.hasPassedNow()) break@rounds; Thread.yield() }
                Thread.yield()
            }
            while (tries++ < 9) {
                val mark = TimeSource.Monotonic.markNow() + timeout
                for (i in 1..3) { if (mark.hasPassedNow()) break }
                listOf(1).forEach { if (mark.hasPassedNow()) return@forEach }
                Thread.yield()
            }
            val mark = TimeSource.Monotonic.markNow() + timeout
            outer@ while (true) { while (ready() == 0) { if (mark.hasPassedNow()) break@outer }; Thread.yield() }
            while (true) { while (ready() == 0) { if (mark.hasPassedNow()) return false }; Thread.yield() }
            while (true) { do { check(!mark.hasPassedNow()) } while (ready() == 0); Thread.yield() }
            while (tries++ < 12) { while (ready() == 0) { if (mark.hasPassedNow()) break }; Thread.yield() }
            return true
        }
    """, Regex("""^while \(ready|while \(true\)"""))

    @Test
    fun `a suspending check is part of the polling, however its result reaches the exit`() = assertAllReported("""
        fun polls() = runBlocking {
            withTimeout(5.seconds) {
                while (true) { if (loadedState() == 1) break; yield() }
                while (true) { val s = loadedState(); if (s == 1) break; yield() }
                while (true) { val s = loadedState(); val isDone = s == 1; if (isDone) break; yield() }
                while (true) { val (s, _) = loadedState() to 1; if (s == 1) break; yield() }
                while (true) { loadedState().let { if (it == 1) return@withTimeout }; yield() }
                while (true) { loadedState().takeIf { it == 1 }?.let { return@withTimeout }; yield() }
                while (true) { when (loadedState()) { 1 -> break }; yield() }
                while (true) { val s = loadedState(); when { s == 1 -> break }; yield() }
                var state = 0
                while (state == 0) { state = loadedState(); yield() }
                while (state < 3) { state += loadedState(); yield() }
                do { state = loadedState(); yield() } while (state == 0)
            }
        }
    """, Regex("""^(while|do) """))

    @Test
    fun `a loop that waits for a signal between its checks is silent`() = assertSilent("""
        fun signals(done: Flow<Int>, latch: CountDownLatch, future: Future<Int>, inbox: Channel<Int>) = runBlocking {
            val queue = LinkedBlockingQueue<Int>()
            withTimeout(5.seconds) {
                while (ready() == 0) { latch.await(20, TimeUnit.MILLISECONDS); yield() }
                while (ready() == 0) { future.get(); yield() }
                while (ready() == 0) { queue.take(); yield() }
                while (true) { val next = queue.poll(20, TimeUnit.MILLISECONDS); if (next == 3) break; yield() }
                while (true) { val next = inbox.receive(); if (next == 3) break; yield() }
                while (true) { val next = done.first { it > 1 }; if (next == 3) break; yield() }
            }
        }
    """)

    @Test
    fun `a loop that works through a collection is silent`() = assertSilent("""
        fun drains(items: Iterator<Int>, queue: ArrayDeque<Int>, list: List<Int>) = runBlocking {
            withTimeout(5.seconds) {
                while (items.hasNext()) { items.next(); yield() }
                while (items.hasNext()) { val item = items.next(); if (item == 3) break; yield() }
                while (queue.isNotEmpty()) { println(queue.removeFirst()); yield() }
                var index = 0
                while (index < list.size) { println(list[index++]); yield() }
            }
        }
    """)

    @Test
    fun `a loop that only looks into a queue or adds up what arrives is reported`() = assertAllReported("""
        fun polls(queue: java.util.Queue<Int>) = runBlocking {
            withTimeout(5.seconds) {
                while (queue.poll() == null) yield()
                while (true) { val item = queue.poll(); if (item != null) break; yield() }
                var received = 0
                while (received < 3) { received += queue.poll() ?: 0; yield() }
                while (received < 3) { val more = ready(); received = received + more; yield() }
                var attempt = 0
                while (loaded(attempt) == 0) { attempt++; yield() }
                while (true) { val s = loaded(attempt); if (s == 1) break; attempt++; yield() }
            }
        }
    """, Regex("""^while """))

    @Test
    fun `a loop counted by any spelling of a step is silent`() = assertSilent("""
        class Attempts { var made = 0 }
        fun counted(step: Int, attempts: Attempts) = runBlocking {
            var tries = 0
            withTimeout(5.seconds) {
                while (tries < 100) { tries = tries + 1; yield() }
                while (tries < 100) { tries = 1 + tries; yield() }
                while (tries < 100) { tries = (tries + step) + 1; yield() }
                while (tries < 100) { tries += step; yield() }
                while (tries < 100) { tries += step * 2; yield() }
                while (tries > 0) { tries -= step; yield() }
                while (tries > 0) { tries = tries - step; yield() }
                while (tries < 100) { tries = tries.inc(); yield() }
                while (tries < 100) { tries = tries.plus(step); yield() }
                while (ready() == 0) { tries = tries + 1; if (tries > 100) break; yield() }
                while (ready() == 0) { tries += step; val isOver = tries > 100; if (isOver) break; yield() }
                while (attempts.made < 100) { attempts.made += step; yield() }
                while (tries < 100) { try { ready() } finally { tries++ }; yield() }
            }
        }
    """)

    @Test
    fun `a loop bounded by a count, frames or a test time source is silent`() = assertSilent("""
        fun bounded(frames: Flow<Int>) = runBlocking {
            val time = TestTimeSource()
            val mark = time.markNow() + 5.seconds
            while (!mark.hasPassedNow()) time += 1.seconds
            var tries = 0
            while (ready() == 0) yield()
            withTimeout(5.seconds) {
                while (ready() == 0 && tries++ < 100) yield()
                while (tries < 100) { yield(); tries++ }
                while (true) { tries += 1; if (tries > 100) break; yield() }
                while (!mark.hasPassedNow()) { time += 1.seconds; yield() }
                while (ready() == 0) { frames.first(); yield() }
                repeat(100) { if (ready() == 0) yield() }
                for (i in 1..100) yield()
            }
        }
        fun selected(timeout: Duration, latch: CountDownLatch) {
            val mark = TimeSource.Monotonic.markNow() + timeout
            while (ready() == 0) {
                check(!mark.hasPassedNow()) { "message" }
                latch.await(20, TimeUnit.MILLISECONDS)
            }
        }
    """)

    @Test
    fun `main sources and lookalike functions are silent`() {
        project.source("main", "Startup", waitTest("fun start() = Thread.sleep(100)"))
        project.source("test", "Lookalike", """
            package other
            class Timer { fun sleep(millis: Long) = millis; fun hasPassedNow() = true }
            fun delay(millis: Long) = millis
            fun yield() = Unit
            fun runBlocking(block: () -> Unit) = block()
            fun <T> withTimeoutOrNull(millis: Long, block: () -> T): T? = block().takeIf { millis > 0 }
            fun lookalikes(timer: Timer) = runBlocking {
                timer.sleep(100)
                delay(100)
                withTimeoutOrNull(100) { 1 }
                kotlin.test.assertNull(withTimeoutOrNull(100) { 1 })
                withTimeoutOrNull(100) { while (!timer.hasPassedNow()) yield() }
            }
            fun ownDelay() = kotlinx.coroutines.runBlocking { delay(100) }
            fun ownBuilder() = runBlocking { kotlinx.coroutines.GlobalScope }
        """)
        assertEquals(emptyList(), findings())
    }

    private fun assertAllReported(body: String, wait: Regex) {
        project.source("test", "WaitTest", waitTest(body))
        val waits = body.lines().map { it.trim() }.filter { wait.containsMatchIn(it) }
        assertEquals(waits, findings())
    }

    private fun assertSilent(body: String) {
        project.source("test", "WaitTest", waitTest(body))
        assertEquals(emptyList(), findings())
    }

    private fun findings(): List<String> {
        androidAndCoroutineTests()
        return project.findings(
            "RealTimeWait",
            Asserter::class.java,
            Assert::class.java,
            Assertions::class.java,
            Truth::class.java,
            CoroutineScope::class.java,
        )
    }

    private fun androidAndCoroutineTests() {
        project.source("main", "SystemClock", """
            package android.os
            object SystemClock {
                fun uptimeMillis() = 1L
                fun sleep(millis: Long) = println(millis)
            }
        """)
        project.source("main", "DateTime", """
            package kotlinx.datetime
            interface Clock {
                fun now(): kotlin.time.Instant
                object System : Clock { override fun now() = kotlin.time.Clock.System.now() }
            }
        """)
        project.source("main", "TestBuilders", """
            package kotlinx.coroutines.test
            import kotlin.coroutines.CoroutineContext
            import kotlin.coroutines.EmptyCoroutineContext
            import kotlinx.coroutines.CoroutineDispatcher
            import kotlinx.coroutines.CoroutineScope
            class TestCoroutineScheduler
            abstract class TestDispatcher : CoroutineDispatcher()
            interface TestScope : CoroutineScope {
                val testScheduler: TestCoroutineScheduler
                val backgroundScope: CoroutineScope
            }
            fun TestScope(): TestScope = TODO()
            fun StandardTestDispatcher(scheduler: TestCoroutineScheduler? = null): TestDispatcher = TODO()
            fun runTest(context: CoroutineContext = EmptyCoroutineContext, body: suspend TestScope.() -> Unit): Unit =
                TODO()
            fun TestScope.runTest(body: suspend TestScope.() -> Unit): Unit = TODO()
        """)
    }

    private fun waitTest(body: String) = """
@file:OptIn(DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class)
import android.os.SystemClock
import java.lang.Thread.sleep as nap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.*
import kotlin.test.assertNull
import kotlin.test.assertNull as nothing
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlin.time.TimeSource
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay as pause
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking as blockingRun
import kotlinx.coroutines.test.*
import kotlinx.coroutines.withTimeout as limit
import kotlinx.coroutines.withTimeoutOrNull as quiet

interface Loader { suspend fun load() }
interface Watch {
    fun isDone(): Boolean
    fun sample()
}
interface ComposeRule { fun waitUntil(timeoutMillis: Long, condition: () -> Boolean) }

val compose: ComposeRule = TODO()
fun ready() = 1
suspend fun loadedState() = 1
suspend fun loaded(attempt: Int) = attempt
suspend fun onPage(block: suspend () -> Unit) = block()
fun onLaunch(block: suspend () -> Unit) = println(block)

${body.trimIndent()}
"""
}
