package dev.marzahn.conventions.testing.selection

import dev.marzahn.conventions.testing.impact.TestImpact
import dev.marzahn.conventions.testing.impact.TestReach

sealed interface Reach {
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
        override fun covers(test: TestReach): Boolean = name in test.sourceFiles
    }
}

fun TestImpact.testsCoveredBy(reaches: Set<Reach>): List<TestReach> =
    testClasses.filter { test -> reaches.any { it.covers(test) } }
