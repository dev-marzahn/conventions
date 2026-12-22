package dev.marzahn.conventions.smokefixture.walk

import android.content.Intent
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
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)

    @Test
    fun opensTheDoor() {
        val context = instrumentation.context
        val launch = checkNotNull(context.packageManager.getLaunchIntentForPackage(APP))
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

        val closedDoor = device.wait(Until.findObject(By.pkg(APP).text("Closed")), STEP_TIMEOUT_MILLIS)
        assertNotNull("The app never showed a closed door", closedDoor)
        closedDoor.click()

        val openDoor = device.wait(Until.findObject(By.pkg(APP).text("Open")), STEP_TIMEOUT_MILLIS)
        assertNotNull("The door did not open", openDoor)
    }
}
