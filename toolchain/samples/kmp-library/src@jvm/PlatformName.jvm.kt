package dev.marzahn.conventions.samples.kmp

actual val platformName: String = "Java ${Runtime.version().feature()}"
