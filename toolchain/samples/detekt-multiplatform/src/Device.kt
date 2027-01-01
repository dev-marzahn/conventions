package dev.marzahn.conventions.samples.detekt

@RequiresOptIn
annotation class Draft

expect class Device() {
    fun describe(prefix: String = "Running on"): String
}

@Draft
internal fun shortName(device: Device): String = device.describe(prefix = "").trim()

fun label(): String = Device().describe() + shortName(Device())
