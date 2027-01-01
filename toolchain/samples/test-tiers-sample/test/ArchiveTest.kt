package dev.marzahn.conventions.samples.tiers

import kotlin.test.Test
import kotlin.test.assertEquals

class ArchiveTest {
    @Test
    fun anEntryIsFoundByItsName() {
        assertEquals("b", Archive(listOf("a", "b")).find("b"))
    }
}
