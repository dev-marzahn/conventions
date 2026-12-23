package dev.marzahn.conventions.gradle.selection

import java.io.File
import java.time.Instant
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import org.w3c.dom.Element

internal data class TestRun(val testClass: String, val startSinceEpoch: Duration, val duration: Duration) {
    companion object {
        fun read(junitXml: File): TestRun? {
            val suite = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(junitXml).documentElement
            val testCase = suite.getElementsByTagName("testcase").item(0) as? Element ?: return null
            return TestRun(
                testClass = testCase.getAttribute("classname").substringBefore('$'),
                startSinceEpoch = Instant.parse(suite.getAttribute("timestamp")).toEpochMilli().milliseconds,
                duration = suite.getAttribute("time").toDouble().seconds,
            )
        }
    }
}

internal fun List<TestRun>.wallTimeByTestClass(): Map<String, Duration> {
    val summed = fold(Duration.ZERO) { sum, run -> sum + run.duration }
    if (summed == Duration.ZERO) return associate { it.testClass to Duration.ZERO }
    val wallTime = maxOf { it.startSinceEpoch + it.duration } - minOf { it.startSinceEpoch }
    return groupingBy { it.testClass }.fold(Duration.ZERO) { share, run -> share + wallTime * (run.duration / summed) }
}
