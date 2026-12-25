package dev.marzahn.conventions.orchestratedfixture

import android.os.ParcelFileDescriptor.AutoCloseInputStream
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.AfterClass
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class CutOffBetweenTestsTest {
    @Test
    fun firstTest() = Unit

    @Test
    fun secondTest() = Unit

    companion object {
        @AfterClass
        @JvmStatic
        fun stopTheOrchestratorBeforeItStartsAnotherTest() {
            val stop = InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("am force-stop androidx.test.orchestrator")
            AutoCloseInputStream(stop).use { it.readBytes() }
        }
    }
}
