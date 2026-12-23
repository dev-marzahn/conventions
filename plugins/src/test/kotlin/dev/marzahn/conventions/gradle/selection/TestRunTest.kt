package dev.marzahn.conventions.gradle.selection

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class TestRunTest {
    @get:Rule
    val dir = TemporaryFolder()

    private fun run(testClass: String, start: Int, seconds: Int) = TestRun(testClass, start.seconds, seconds.seconds)

    private fun junitXml(suite: String): File =
        dir.newFile().apply { writeText("""<?xml version="1.0" encoding="UTF-8"?>""" + "\n" + suite.trimIndent()) }

    @Test
    fun `the wall time comes from the start and the seconds in the test results, a nested class's with its outer's`() {
        val results = listOf(
            """
            <testsuite name="data.StoreTest" tests="2" timestamp="2026-12-23T05:00:00.000Z" time="1.5">
              <testcase name="loads()" classname="data.StoreTest" time="0.5"/>
              <testcase name="saves()" classname="data.StoreTest" time="1.0"/>
            </testsuite>
            """,
            """
            <testsuite name="Empty" tests="1" timestamp="2026-12-23T05:00:01.500Z" time="0.25">
              <testcase name="loads()" classname="data.StoreTest${'$'}Empty" time="0.25"/>
            </testsuite>
            """,
            """
            <testsuite name="data.RowTest" tests="1" timestamp="2026-12-23T05:00:01.750Z" time="0.25">
              <testcase name="reads()" classname="data.RowTest" time="0.25"/>
            </testsuite>
            """,
            """<testsuite name="data.NoTest" tests="0" timestamp="2026-12-23T04:00:00.000Z" time="9.0"/>""",
        )

        assertEquals(
            mapOf("data.StoreTest" to 1.75.seconds, "data.RowTest" to 0.25.seconds),
            results.map(::junitXml).mapNotNull(TestRun::read).wallTimeByTestClass(),
        )
    }

    @Test
    fun `classes that run in parallel share the wall time by how long each takes`() {
        val inParallel = listOf(run("Long", start = 100, seconds = 6), run("Short", start = 100, seconds = 2))

        assertEquals(mapOf("Long" to 4.5.seconds, "Short" to 1.5.seconds), inParallel.wallTimeByTestClass())
    }

    @Test
    fun `the nested classes of a test class count as one with it`() {
        val oneAfterTheOther = listOf(
            run("Outer", start = 100, seconds = 1),
            run("Outer", start = 101, seconds = 2),
            run("Other", start = 103, seconds = 1),
        )

        assertEquals(mapOf("Outer" to 3.seconds, "Other" to 1.seconds), oneAfterTheOther.wallTimeByTestClass())
    }

    @Test
    fun `classes too quick to measure take no time`() {
        val tooQuick = listOf(run("Quick", start = 100, seconds = 0))

        assertEquals(mapOf("Quick" to Duration.ZERO), tooQuick.wallTimeByTestClass())
    }
}
