package dev.marzahn.conventions.kotlinnightly.withouttests

import org.junit.Ignore
import org.junit.Test

class SkippedOnDeviceTest {
    @Ignore("Planted module in which no test runs")
    @Test
    fun isSkipped() = Unit
}
