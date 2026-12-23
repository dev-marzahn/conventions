package dev.marzahn.conventions.gradle.selection

import dev.marzahn.conventions.gradle.ModuleTestClass
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import org.junit.Rule
import org.junit.rules.TemporaryFolder

private const val FIRST_END = 1_798_000_000_000

class TestRunHistoryTest {
    @get:Rule
    val dir = TemporaryFolder()

    private val directory by lazy { dir.root.resolve("not/yet/there") }
    private val history by lazy { TestRunHistory(directory) }

    private fun run(number: Int) = TestRun(
        TimeSpan(startMillis = FIRST_END, endMillis = FIRST_END + number),
        listOf(TestClassTime(ModuleTestClass(":app", "sample.ScreenTest"), number.milliseconds)),
    )

    @Test
    fun `the latest fifty runs are kept, from the latest on`() {
        (1..53).shuffled().forEach { history.add(run(it)) }

        assertEquals((53 downTo 4).map(::run), history.latest())
        assertEquals(50, directory.listFiles().orEmpty().size)
    }

    @Test
    fun `builds that finish at once each keep their run`() {
        val builds = Executors.newFixedThreadPool(8)
        try {
            builds.invokeAll(List(40) { Callable { TestRunHistory(directory).add(run(7)) } }).forEach { it.get() }
        } finally {
            builds.shutdown()
        }

        assertEquals(List(40) { run(7) }, history.latest())
    }

    @Test
    fun `what a killed build left unfinished is removed, and what another build is writing stays`() {
        directory.mkdirs()
        val left = directory.resolve("run1.tmp").apply { writeText("") }
        left.setLastModified(System.currentTimeMillis() - 2.hours.inWholeMilliseconds)
        val beingWritten = directory.resolve("run2.tmp").apply { writeText("") }

        history.add(run(1))

        assertEquals(listOf(beingWritten), directory.listFiles { file -> file.extension == "tmp" }.orEmpty().toList())
        assertEquals(listOf(run(1)), history.latest())
    }

    @Test
    fun `an entry that can't be read is passed over`() {
        history.add(run(1))
        val cutOff = "$FIRST_END\t"
        val withoutATime = "$FIRST_END\t$FIRST_END\n:app"
        val withATimeTooLong = "$FIRST_END\t${"9".repeat(30)}"
        listOf("", "times", cutOff, withoutATime, withATimeTooLong).forEachIndexed { index, text ->
            directory.resolve("${FIRST_END + index}-broken.txt").writeText(text)
        }
        directory.resolve("${FIRST_END + 9}-directory.txt").mkdir()

        assertEquals(listOf(run(1)), history.latest())
    }
}
