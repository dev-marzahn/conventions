package dev.marzahn.conventions.flagsfixture

import dev.marzahn.conventions.features.Features

fun main() {
    println("CANARY_ONLY is ${if (Features.CANARY_ONLY) "on" else "off"}")
}
