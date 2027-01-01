package dev.marzahn.conventions.kotlincheck

import kotlin.test.Test
import kotlin.test.fail
import org.junit.jupiter.api.Tag

@Tag("heavy")
class PlantedHeavyTest {
    @Test
    fun plantedHeavyFailure() {
        fail("The check must leave heavy tests out")
    }
}
