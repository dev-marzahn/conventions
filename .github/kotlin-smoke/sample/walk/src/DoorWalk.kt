package dev.marzahn.conventions.kotlinsmoke.walk

import dev.marzahn.conventions.kotlinsmoke.steps.OpenApp
import org.junit.Test

class DoorWalk {
    @Test
    fun opensTheDoor() {
        val app = OpenApp()
        app.door("Closed").click()
        app.door("Open")
    }
}
