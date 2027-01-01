package dev.marzahn.conventions.kotlinnightly

import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.jupiter.api.Tag

@Tag("heavy")
class HeavyChannelTest {
    @Test
    fun heavyTestsRunOnTheNightlyChannel() {
        assertEquals("nightly", System.getenv("CONVENTIONS_CHANNEL"))
    }
}
