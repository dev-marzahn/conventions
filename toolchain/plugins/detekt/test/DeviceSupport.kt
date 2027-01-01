package dev.marzahn.conventions.toolchain.detekt

import android.os.Build

object DeviceSupport {
    val startsDevices: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
}
