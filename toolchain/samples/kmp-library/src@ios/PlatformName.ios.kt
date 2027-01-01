package dev.marzahn.conventions.samples.kmp

import platform.UIKit.UIDevice

actual val platformName: String = "iOS ${UIDevice.currentDevice.systemVersion}"
