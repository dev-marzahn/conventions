package dev.marzahn.conventions.kotlinnightly.hanging

import org.junit.Test

class HangingOnDeviceTest {
    @Test
    fun neverEnds() {
        Thread.sleep(Long.MAX_VALUE)
    }
}
