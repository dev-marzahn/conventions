package dev.marzahn.conventions.orchestratedfixture

import androidx.test.platform.app.InstrumentationRegistry

internal fun thisProcessRuns(testMethod: String): Boolean {
    val testOfThisProcess =
        requireNotNull(InstrumentationRegistry.getArguments().getString("class")) {
            "No \"class\" argument names the test of this process: the test orchestrator must run this test"
        }
    return testOfThisProcess.endsWith("#$testMethod")
}
