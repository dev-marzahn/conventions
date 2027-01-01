package dev.marzahn.conventions.kotlinnightly.failing

import dev.marzahn.conventions.kotlinnightly.greeting
import org.junit.Assert.assertEquals
import org.junit.Test

class FailingOnDeviceTest {
    @Test
    fun plantedDeviceFailure() {
        assertEquals("Goodbye device", greeting("device"))
    }
}
