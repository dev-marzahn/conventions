package dev.marzahn.conventions.kotlinsmoke.withouttests

import dev.marzahn.conventions.kotlinsmoke.steps.OpenApp
import org.junit.Ignore
import org.junit.Test

class SkippedWalk {
    @Ignore("Planted walk in which no test runs")
    @Test
    fun isSkipped() {
        OpenApp().door("Closed").click()
    }
}
