package dev.marzahn.conventions.gradle

import org.gradle.api.logging.Logging
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.TestDescriptor
import org.gradle.api.tasks.testing.TestListener
import org.gradle.api.tasks.testing.TestResult
import org.gradle.process.CommandLineArgumentProvider

private const val OVER_LIMIT_FAILURE = "dev.marzahn.conventions.testing.FastTestOverLimit"

internal const val DEFAULT_FAST_TEST_LIMIT_SECONDS = 10

internal fun Test.failTestsOver(limitSeconds: Provider<Int>) {
    val onCi = project.providers.environmentVariable("CI").orNull.toBoolean()
    if (onCi) return
    jvmArgumentProviders.add(FastTestLimit(limitSeconds))
    addTestListener(OverLimitMessages())
}

private class FastTestLimit(@get:Input val limitSeconds: Provider<Int>) : CommandLineArgumentProvider {
    override fun asArguments(): List<String> = listOf("-Dconventions.fastTestLimitSeconds=${limitSeconds.get()}")
}

private class OverLimitMessages : TestListener {
    override fun beforeSuite(suite: TestDescriptor) = Unit

    override fun afterSuite(suite: TestDescriptor, result: TestResult) = Unit

    override fun beforeTest(test: TestDescriptor) = Unit

    override fun afterTest(test: TestDescriptor, result: TestResult) {
        result.failures.map { it.details }
            .filter { it.className == OVER_LIMIT_FAILURE }
            .forEach { logger.error("${test.className} > ${test.displayName}: ${it.message}") }
    }

    private companion object {
        val logger = Logging.getLogger(OverLimitMessages::class.java)
    }
}
