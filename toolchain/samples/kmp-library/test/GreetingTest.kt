package dev.marzahn.conventions.samples.kmp

import kotlin.test.Test
import kotlin.test.assertTrue

class GreetingTest {
    @Test
    fun theGreetingNamesThePlatform() {
        assertTrue(platformName in greeting())
    }
}
