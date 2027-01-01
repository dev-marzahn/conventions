package dev.marzahn.conventions.toolchain.detekt

import android.os.Build

object DeviceSupport {
    val screenWidthPx: Int = 1080
    val startsDevices: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
}
