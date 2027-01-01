package dev.marzahn.conventions.kotlincheck

import kotlin.test.Test
import kotlin.test.assertTrue

class GreetingTest {
    @Test
    fun namesThePlatform() {
        assertTrue(platformName() in greeting())
    }
}
