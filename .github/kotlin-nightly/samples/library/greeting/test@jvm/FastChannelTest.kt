package dev.marzahn.conventions.kotlinnightly

import kotlin.test.Test
import kotlin.test.assertNull

class FastChannelTest {
    @Test
    fun fastTestsRunOnNoChannel() {
        assertNull(System.getenv("CONVENTIONS_CHANNEL"))
    }
}
