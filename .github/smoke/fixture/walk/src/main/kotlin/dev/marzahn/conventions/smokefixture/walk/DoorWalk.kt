package dev.marzahn.conventions.smokefixture.walk

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

private const val APP = "dev.marzahn.conventions.smokefixture"
private const val STEP_TIMEOUT_MILLIS = 10_000L

@RunWith(AndroidJUnit4::class)
class DoorWalk {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Test
    fun opensTheDoor() {
        device.executeShellCommand("am start -W -n $APP/.MainActivity")

        val closedDoor = device.wait(Until.findObject(By.pkg(APP).text("Closed")), STEP_TIMEOUT_MILLIS)
        assertNotNull("The app never showed a closed door", closedDoor)
        closedDoor.click()

        val openDoor = device.wait(Until.findObject(By.pkg(APP).text("Open")), STEP_TIMEOUT_MILLIS)
        assertNotNull("The door did not open", openDoor)
    }
}
