package dev.marzahn.conventions.kotlinsmoke.hanging

import dev.marzahn.conventions.kotlinsmoke.steps.OpenApp
import org.junit.Test

class HangingWalk {
    @Test
    fun neverEnds() {
        OpenApp().door("Closed")
        Thread.sleep(Long.MAX_VALUE)
    }
}
