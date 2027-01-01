package dev.marzahn.conventions.samples.version

import dev.marzahn.conventions.version.AppVersion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GivenVersionTest {
    @Test
    fun `the version is the one the build was given`() {
        val given = System.getenv("CONVENTIONS_VERSION")
        if (given == null) {
            assertEquals("0.0.0", AppVersion.NAME)
        } else {
            assertTrue(
                given == AppVersion.NAME || given == "v${AppVersion.NAME}",
                "The build was given $given, but the code has ${AppVersion.NAME}",
            )
        }
    }
}
