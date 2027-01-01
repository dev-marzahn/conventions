package dev.marzahn.conventions.testing.toolchain

const val TESTS_VARIABLE = "CONVENTIONS_TESTS"
const val CHANGED_FILES_VARIABLE = "CONVENTIONS_CHANGED_FILES"
const val TEST_RESULTS_VARIABLE = "CONVENTIONS_TEST_RESULTS"

enum class RequestedTests(val value: String?) {
    FAST(null),
    AFFECTED("affected"),
    HEAVY("heavy"),
}
