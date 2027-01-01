package dev.marzahn.conventions.testing

import org.junit.platform.engine.FilterResult
import org.junit.platform.engine.TestDescriptor
import org.junit.platform.launcher.PostDiscoveryFilter

class SelectedTestsFilter : PostDiscoveryFilter {
    private val selection = TestProcess.current.selection

    override fun apply(test: TestDescriptor): FilterResult = selection.apply(test)
}
