package dev.marzahn.conventions.samples.copypaste

fun invoiceTotal(prices: List<Int>): Int = prices.filter { it > 0 }.map { it * 2 }.sum()
