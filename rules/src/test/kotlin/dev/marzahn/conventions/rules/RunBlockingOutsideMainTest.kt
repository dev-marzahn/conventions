package dev.marzahn.conventions.rules

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class RunBlockingOutsideMainTest {
    @get:Rule val project = TemporaryFolder()

    @Test
    fun `runBlocking is reported in main sources outside a main function`() {
        runBlockingSources()

        assertEquals(
            listOf(
                "fun start() = kotlinx.coroutines.runBlocking { }",
                "fun main(args: Array<String>) = runBlocking { delay(12) }",
                "fun load() = runBlocking { delay(2) }",
                "fun aliased() = blocking { delay(3) }",
                "fun main() = runBlocking { delay(4) }",
                "fun main(args: Array<String>) = runBlocking { delay(5) }",
            ),
            project.findings("RunBlockingOutsideMain", CoroutineScope::class.java),
        )
    }

    private fun runBlockingSources() {
        project.source("main", "App", """
            import kotlinx.coroutines.delay
            import kotlinx.coroutines.runBlocking
            import kotlinx.coroutines.runBlocking as blocking

            fun main() = runBlocking { delay(1) }

            object CliEntry {
                @JvmStatic
                fun main(args: Array<String>) = runBlocking { delay(10) }
            }

            class CompanionEntry {
                companion object {
                    @JvmStatic
                    fun main(args: Array<String>) = runBlocking { delay(11) }
                }
            }

            object NonStaticEntry {
                fun main(args: Array<String>) = runBlocking { delay(12) }
            }

            class Settings {
                fun load() = runBlocking { delay(2) }
                fun aliased() = blocking { delay(3) }
                fun main() = runBlocking { delay(4) }
                fun main(args: Array<String>) = runBlocking { delay(5) }
            }
        """)
        project.source("main", "Lookalike", """
            package other
            fun runBlocking(block: () -> Unit) = block()
            fun lookalike() = runBlocking { }
        """)
        project.source("jvmMain", "Desktop", """
            fun start() = kotlinx.coroutines.runBlocking { }
            fun main(args: Array<String>) {
                fun nested() = kotlinx.coroutines.runBlocking { }
                nested()
            }
        """)
        project.source("test", "AppTest", """
            import kotlinx.coroutines.runBlocking
            fun loads() = runBlocking { }
        """)
        project.source("jvmTest", "DesktopTest", """
            fun starts() = kotlinx.coroutines.runBlocking { }
        """)
    }
}
