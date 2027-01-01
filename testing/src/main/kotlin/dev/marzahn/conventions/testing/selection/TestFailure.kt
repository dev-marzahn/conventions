package dev.marzahn.conventions.testing.selection

private const val LONGEST_MESSAGE = 2_000

class TestFailure(val testClass: ModuleTestClass, testName: String, cause: String) {
    val description: String = "${testName.removeSuffix("()")}: $cause"
}

fun List<TestFailure>.message(): String = joinToString("\n") { it.description }.take(LONGEST_MESSAGE)
