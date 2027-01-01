package dev.marzahn.conventions.samples.jvm

data class Temperature(val celsius: Double) {
    val fahrenheit: Double get() = celsius * 9 / 5 + 32
}
