package dev.marzahn.conventions.samples.detekt.variants

import kotlin.test.Test
import kotlin.test.assertTrue

class TitleTest {
    @Test
    fun `the title names the variant`() {
        assertTrue(BuildVariant.label in title())
    }
}
