package dev.marzahn.conventions.devicefixture

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OutcomeDeviceTest {
    @Test
    fun passesOnlyInThePassingFlavor() {
        assertEquals("pass", InstrumentationRegistry.getArguments().getString("outcome"))
    }
}
