package dev.marzahn.conventions.samples.kmp

import android.os.Build

actual val platformName: String = "Android ${Build.VERSION.SDK_INT}"
