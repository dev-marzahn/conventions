package dev.marzahn.conventions.samples.detekt

import android.content.Context
import android.os.Build

actual class Device {
    val sdk: Int = Build.VERSION.SDK_INT

    actual fun describe(prefix: String): String = "$prefix Android $sdk"
}

fun attribution(context: Context): String? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) context.attributionTag else null
