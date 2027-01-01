package dev.marzahn.conventions.samples.detekt

import kotlin.test.Test
import kotlin.test.assertTrue

class JavaDeviceTest {
    @Test
    fun `this project's Java is a recent one`() {
        val digits: String? = Regex("\\d+").find(label())?.value
        assertTrue(digits!!.toInt() >= 17 && isRecent(Device()))
    }
}
