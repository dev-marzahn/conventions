package dev.marzahn.conventions.testing.toolchain

import dev.marzahn.conventions.testing.selection.ChangeReachesTest
import dev.marzahn.conventions.testing.selection.ChangedFiles
import dev.marzahn.conventions.testing.selection.testsCoveredBy
import java.io.File
import java.nio.file.Path

internal class TestsInReach private constructor(
    private val changeIsEmpty: Boolean,
    private val compiledTestClasses: Set<String>,
    val testClasses: Set<String>,
) {
    fun reached(testClass: String): ChangeReachesTest = when {
        changeIsEmpty || testClass in testClasses -> ChangeReachesTest.YES
        testClass in compiledTestClasses -> ChangeReachesTest.NO
        else -> ChangeReachesTest.UNKNOWN
    }

    companion object {
        fun of(changedFiles: File): TestsInReach {
            val changedPaths = ChangedFiles.read(changedFiles).map { it.path }
            val build = KotlinToolchainBuild(
                moduleDirectory = Path.of("").toRealPath().toFile(),
                classPath = System.getProperty("java.class.path").split(File.pathSeparator).map(::File),
            )
            val testsInReach = build.testImpact.testsCoveredBy(build.reachesOf(changedPaths))
            return TestsInReach(
                changeIsEmpty = changedPaths.isEmpty(),
                compiledTestClasses = build.testImpact.testClasses.mapTo(mutableSetOf()) { it.testClass },
                testClasses = testsInReach.mapTo(mutableSetOf()) { it.testClass },
            )
        }
    }
}
