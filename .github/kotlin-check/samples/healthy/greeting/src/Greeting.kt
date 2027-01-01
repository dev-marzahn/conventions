package dev.marzahn.conventions.kotlincheck

fun greeting(): String = "Hello from ${platformName()}"

expect fun platformName(): String
