package dev.marzahn.conventions.samples.tiers

import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.jupiter.api.Tag

@Tag("heavy")
class FullArchiveTest {
    @Test
    fun everyEntryIsFound() {
        val names = List(5_000) { "entry $it" }
        val archive = Archive(names)

        assertEquals(names, names.map(archive::find))
    }
}
