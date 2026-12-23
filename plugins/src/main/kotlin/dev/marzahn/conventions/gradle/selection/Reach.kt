package dev.marzahn.conventions.gradle.selection

import dev.marzahn.conventions.gradle.impact.TestImpact
import dev.marzahn.conventions.gradle.impact.TestReach

internal sealed interface Reach {
    fun covers(test: TestReach): Boolean

    data object EveryTest : Reach {
        override fun covers(test: TestReach): Boolean = true
    }

    data object KonsistTests : Reach {
        override fun covers(test: TestReach): Boolean = test.usesKonsist
    }

    data class Module(val path: String) : Reach {
        override fun covers(test: TestReach): Boolean = path in test.modules
    }

    data class CompiledSource(val name: String) : Reach {
        override fun covers(test: TestReach): Boolean = name in test.distanceBySourceFile
    }
}

internal fun TestImpact.testClassesCoveredBy(reaches: Set<Reach>): List<String> =
    testClasses.filter { test -> reaches.any { it.covers(test) } }.map { it.testClass }
