package dev.marzahn.conventions.rules

import android.os.Device
import java.io.File
import kotlin.test.Asserter
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import unchanged.Guards

class UnchangedClassesTest {
    @get:Rule
    val project = TemporaryFolder()

    private val classes = File(Guards::class.java.protectionDomain.codeSource.location.toURI())
    private val database = File(requireNotNull(javaClass.getResource("/api-versions.xml")).toURI())

    @Test
    fun `a val of an unchanged file counts as a version guard, and any other call is reported`() {
        project.source("main", "Use", GUARDED_CALLS + UNGUARDED_CALLS)

        assertEquals(UNGUARDED_CALLS.trim().lines(), newApiFindings(unchangedClasses = listOf(classes)))
    }

    @Test
    fun `a val of another module's class file counts as no version guard`() {
        project.source("main", "Use", GUARDED_CALLS)

        assertEquals(CALLS_GUARDED_BY_A_VAL.trim().lines(), newApiFindings(unchangedClasses = emptyList()))
    }

    @Test
    fun `an expected value from an unchanged test file is no production token`() {
        project.source("test", "Layout", ASSERTIONS)

        assertEquals(emptyList(), designFindings(unchangedClasses = listOf(classes)))
    }

    @Test
    fun `an expected value from another module's class file is a production token`() {
        project.source("test", "Layout", ASSERTIONS)

        assertEquals(
            listOf("assertEquals(WIDTH_PX, width)", "assertEquals(Fixtures.HEIGHT_PX, height)"),
            designFindings(unchangedClasses = emptyList()),
        )
    }

    private fun newApiFindings(unchangedClasses: List<File>): List<String> = findings(
        """
        |  NewApi:
        |    active: true
        |    minSdk: 26
        |    apiDatabase: '${database.path}'
        |    unchangedClasses: $unchangedClasses
        """.trimMargin(),
        Device::class.java,
    )

    private fun designFindings(unchangedClasses: List<File>): List<String> = findings(
        """
        |  RestatedDesignValue:
        |    active: true
        |    unchangedClasses: $unchangedClasses
        """.trimMargin(),
        Asserter::class.java,
    )

    private fun findings(ruleConfig: String, library: Class<*>): List<String> {
        val config = project.newFile("detekt.yml").apply {
            writeText(
                """
                |conventions:
                |  active: true
                |$ruleConfig
                """.trimMargin(),
            )
        }
        return detektFindings(project.root.resolve("src"), config, Guards::class.java, library)
            .map { it.entity.location }
            .sortedBy { it.source.line }
            .map { it.path.toFile().readLines()[it.source.line - 1].trim() }
    }

    private companion object {
        const val CALLS_GUARDED_BY_A_VAL = """
fun whenTrue(d: Device) { if (modern) d.start() }
fun whenFalse(d: Device) { if (old) Unit else d.start() }
fun afterExit(d: Device) { if (!modern) return; d.start() }
fun together(d: Device, flag: Boolean) { if (flag && Guards.nested) d.start() }
fun shortCircuit(d: Device) { old || d.start() == Unit }
"""

        const val GUARDED_CALLS = """
import android.os.Build.VERSION.SDK_INT
import android.os.Device
import unchanged.*
$CALLS_GUARDED_BY_A_VAL
fun compiledLevel(d: Device) { if (SDK_INT >= TIRAMISU) d.start() }
"""

        const val UNGUARDED_CALLS = """
fun unguarded(d: Device) = d.start()
fun otherBranch(d: Device, flag: Boolean) { if (flag) d.start() }
fun afterwards(d: Device) { if (modern) Unit; d.start() }
fun changeable(d: Device) { if (mutable) d.start() }
fun function(d: Device) { if (supported()) d.start() }
"""

        const val ASSERTIONS = """
import kotlin.test.assertEquals
import unchanged.*
fun layout(width: Int, height: Int) {
    assertEquals(WIDTH_PX, width)
    assertEquals(Fixtures.HEIGHT_PX, height)
}
"""
    }
}
