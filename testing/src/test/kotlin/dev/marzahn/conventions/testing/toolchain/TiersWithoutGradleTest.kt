package dev.marzahn.conventions.testing.toolchain

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

private const val SAMPLES = "dev.marzahn.conventions.testing.sample"

class TiersWithoutGradleTest {
    private val sampleClasses =
        File(Class.forName("$SAMPLES.TimedCases").protectionDomain.codeSource.location.toURI())
    private val tieredClasses = arrayOf("--scan-class-path=$sampleClasses", "--include-classname=.*Tiered.*")
    private val timedClass = "--select-class=$SAMPLES.TimedCases"

    private fun run(
        vararg console: String,
        environment: Map<String, String> = emptyMap(),
        jvmArguments: List<String> = emptyList(),
    ): ConsoleRun = runWithoutGradle(listOf(sampleClasses), console.toList(), environment, jvmArguments)

    @Test
    fun `heavy tests run only when asked for, alone, and one can be named`() {
        val heavy = mapOf("CONVENTIONS_TESTS" to "heavy")

        assertEquals(setOf("TieredCases.fast", "TieredVintageCases.fast"), run(*tieredClasses).testsRun)
        assertEquals(
            setOf("TieredCases.heavy", "TieredCases\$HeavyGroup.inHeavyClass", "TieredVintageCases.heavy"),
            run(*tieredClasses, environment = heavy).passed,
        )
        assertEquals(
            setOf("TieredVintageCases.heavy"),
            run("--select-class=$SAMPLES.TieredVintageCases", environment = heavy).passed,
        )
        assertEquals(
            setOf("TieredCases.heavy"),
            run("--select-method=$SAMPLES.TieredCases#heavy()", environment = heavy).passed,
        )
    }

    @Test
    fun `a request the run doesn't know fails it, naming the variable`() {
        val run = run(*tieredClasses, environment = mapOf("CONVENTIONS_TESTS" to "slow"))

        assertNotEquals(0, run.exitCode)
        assertEquals(emptySet(), run.testsRun)
        assertContains(run.output, "CONVENTIONS_TESTS is slow")
    }

    @Test
    fun `a fast test over the limit fails unless it raises the limit, and no test does on CI`() {
        val sharedLimitOfZero = listOf("-Dconventions.fastTestLimitSeconds=0")

        val run = run(timedClass, jvmArguments = sharedLimitOfZero)

        assertEquals(
            setOf("TimedCases.sharedLimit", "TimedCases\$Raised.loweredOnTheTest"),
            run.messageByFailedTest.keys,
        )
        assertContains(
            run.messageByFailedTest.getValue("TimedCases.sharedLimit"),
            "over the limit of 0.0 s for this fast test. Make it faster, raise its own limit with " +
                "@TimeLimit(seconds = ...) from dev.marzahn.conventions.testing on the test or its class, " +
                "or move it to the heavy tier with @Tag(\"heavy\").",
        )
        assertEquals(setOf("TimedCases\$Raised.loweredOnTheTest"), run(timedClass).messageByFailedTest.keys)
        assertEquals(
            emptySet(),
            run(timedClass, environment = mapOf("CI" to "true"), jvmArguments = sharedLimitOfZero)
                .messageByFailedTest.keys,
        )
    }
}
