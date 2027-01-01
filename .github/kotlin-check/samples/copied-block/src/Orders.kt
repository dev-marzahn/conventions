fun orderTotal(prices: List<Int>): Int = prices.filter { it > 0 }.map { it * 2 }.sum()

fun refundTotal(prices: List<Int>): Int = prices.filter { it > 0 }.map { it * 2 }.sum()
