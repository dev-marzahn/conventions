package dev.marzahn.conventions.samples.features

import dev.marzahn.conventions.features.Features
import dev.marzahn.conventions.version.AppVersion
import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerTest {
    @Test
    fun `the new player opens in every channel but release`() {
        val channel = System.getenv("CONVENTIONS_CHANNEL") ?: "release"
        val isNewPlayerOn = channel != "release"
        assertEquals(isNewPlayerOn, Features.NEW_PLAYER)

        val player = if (isNewPlayerOn) "New player" else "Old player"
        assertEquals("$player ${AppVersion.NAME}", playerTitle())
    }
}
