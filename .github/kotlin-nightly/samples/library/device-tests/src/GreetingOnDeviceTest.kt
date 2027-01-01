package dev.marzahn.conventions.kotlinnightly.devicetests

import dev.marzahn.conventions.kotlinnightly.greeting
import org.junit.Assert.assertEquals
import org.junit.Test

class GreetingOnDeviceTest {
    @Test
    fun greetsByName() {
        assertEquals("Hello device", greeting("device"))
    }
}
