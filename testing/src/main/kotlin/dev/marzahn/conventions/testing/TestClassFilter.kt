package dev.marzahn.conventions.testing

import org.junit.platform.engine.Filter
import org.junit.platform.engine.FilterResult
import org.junit.platform.engine.TestDescriptor
import org.junit.platform.engine.support.descriptor.ClassSource

internal class TestClassFilter(selectedClasses: Lazy<Set<String>>) : Filter<TestDescriptor> {
    private val selectedClasses by selectedClasses

    override fun apply(test: TestDescriptor): FilterResult =
        FilterResult.includedIf(topLevelClassOf(test)?.let { it.name in selectedClasses } ?: true)

    private fun topLevelClassOf(test: TestDescriptor): Class<*>? =
        generateSequence(test) { it.parent.orElse(null) }
            .mapNotNull { it.source.orElse(null) as? ClassSource }
            .lastOrNull()
            ?.let { source -> generateSequence(source.javaClass) { it.enclosingClass }.last() }
}
