package dev.marzahn.conventions.kotlinsmoke.freezing

import dev.marzahn.conventions.kotlinsmoke.steps.OpenApp
import org.junit.Test

class FreezingWalk {
    @Test
    fun freezesTheApp() {
        OpenApp(freezesAtTheDoor = true).door("Closed").click()
    }
}
