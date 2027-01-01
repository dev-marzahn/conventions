package dev.marzahn.conventions.samples.jvm

import kotlin.test.Test
import kotlin.test.assertEquals

class TemperatureTest {
    @Test
    fun `water boils at 212 degrees Fahrenheit`() {
        assertEquals(212.0, Temperature(celsius = 100.0).fahrenheit)
    }
}
