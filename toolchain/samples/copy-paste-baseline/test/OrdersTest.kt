package dev.marzahn.conventions.samples.copypaste

import kotlin.test.Test
import kotlin.test.assertEquals

class OrdersTest {
    private fun expectedTotal(prices: List<Int>): Int = prices.filter { it > 0 }.map { it * 2 }.sum()

    @Test
    fun `prices below zero do not count`() {
        assertEquals(expectedTotal(listOf(3, 4)), orderTotal(listOf(-1, 3, 4)))
    }
}
