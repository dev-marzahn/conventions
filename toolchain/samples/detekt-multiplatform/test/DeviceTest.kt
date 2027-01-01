package dev.marzahn.conventions.samples.detekt

import kotlin.test.Test
import kotlin.test.assertTrue

class DeviceTest {
    @Test
    fun theShortNameIsPartOfTheLabel() {
        assertTrue(shortName(Device()) in label())
    }
}
