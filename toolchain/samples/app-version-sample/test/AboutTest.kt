package dev.marzahn.conventions.samples.version

import dev.marzahn.conventions.version.AppVersion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AboutTest {
    @Test
    fun commonAndPlatformCodeReadTheVersionThatTestsRead() {
        assertEquals("Sample ${AppVersion.NAME}", ABOUT)
        assertTrue(aboutThisPlatform.startsWith("$ABOUT for "), aboutThisPlatform)
    }
}
