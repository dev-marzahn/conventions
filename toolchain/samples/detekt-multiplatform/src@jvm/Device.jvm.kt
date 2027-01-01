package dev.marzahn.conventions.samples.detekt

actual class Device {
    val javaVersion: Int = JavaRuntime.feature()

    actual fun describe(prefix: String): String = "$prefix Java $javaVersion"
}

fun isRecent(device: Device): Boolean = device.javaVersion > JavaRuntime.OLDEST
