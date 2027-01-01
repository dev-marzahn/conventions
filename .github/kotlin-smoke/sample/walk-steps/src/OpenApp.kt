package dev.marzahn.conventions.kotlinsmoke.steps

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until

private const val APP = "dev.marzahn.conventions.kotlinsmoke"
private const val STEP_TIMEOUT_MILLIS = 10_000L

class OpenApp(freezesAtTheDoor: Boolean = false) {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)

    init {
        val context = instrumentation.context
        val launch = checkNotNull(context.packageManager.getLaunchIntentForPackage(APP)) { "$APP is not installed" }
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("freezesAtTheDoor", freezesAtTheDoor)
        context.startActivity(launch)
    }

    fun door(state: String): UiObject2 =
        checkNotNull(device.wait(Until.findObject(By.pkg(APP).text(state)), STEP_TIMEOUT_MILLIS)) {
            "The app never showed a door that is $state"
        }
}
