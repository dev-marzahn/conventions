package dev.marzahn.conventions.samples.detekt

import platform.UIKit.UIDevice

actual class Device {
    actual fun describe(prefix: String): String = "$prefix iOS ${UIDevice.currentDevice.systemVersion}"
}
