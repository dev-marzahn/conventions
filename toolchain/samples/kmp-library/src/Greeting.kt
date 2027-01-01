package dev.marzahn.conventions.samples.kmp

expect val platformName: String

fun greeting(): String = "Hello from $platformName"
