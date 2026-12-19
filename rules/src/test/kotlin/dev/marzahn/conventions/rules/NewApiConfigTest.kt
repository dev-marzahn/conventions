package dev.marzahn.conventions.rules

import dev.detekt.test.TestConfig
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.createEnvironment
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

class NewApiConfigTest {
    @Test
    fun `a typed run without minSdk fails instead of checking nothing`() {
        val rule = NewApi(TestConfig("apiDatabase" to "/missing/api-versions.xml"))
        val error = assertFailsWith<IllegalArgumentException> {
            rule.lintWithContext(createEnvironment(), "fun f() = Unit")
        }
        assertContains(error.message.orEmpty(), "conventions.NewApi requires")
    }
}
