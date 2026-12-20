package dev.marzahn.conventions.rules

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.Flow
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class FallbackWithoutCauseTest {
    @get:Rule val project = TemporaryFolder()

    @Test
    fun `fallbacks that keep no cause are reported, those that log, wrap or rethrow it are not`() {
        flowFallbackSource()
        resultAndCatchSource()
        val overrides = project.newFile("fallbacks.yml").apply {
            writeText(
                """
                conventions:
                  FallbackWithoutCause:
                    fallbackFunctions: ['app.failingAs']
                """.trimIndent(),
            )
        }

        val byRule = project.findingsByRule(
            setOf("FallbackWithoutCause", "SwallowedException"),
            Flow::class.java,
            overrides = overrides,
        )

        assertEquals(
            listOf(
                "names.catch { emit(\"none\") },",
                "names.catch { _ -> emitAll(flowOf(\"none\")) },",
                "names.recovering { emit(\"none\") },",
                "names.catch { cause -> listOf(1).forEach { emit(it.toString()) } },",
                "names.catch { this.emit(\"qualified\") },",
                "names.catch { flow<String> { this@catch.emit(\"outer\") } },",
                "names.catch { this.emitAll(flowOf(\"qualifiedAll\")) },",
                "runCatching { parse(text) }.getOrNull(),",
                "runCatching { parse(text) }.getOrDefault(0),",
                "(text.runCatching { parse(this) }).getOrElse { 0 },",
                "runCatching { parse(text) }.getOrElse(fun(_: Throwable): Int = 0),",
                "failingAs(0) { parse(\"1\") },",
                "failingAs({ 0 }) { parse(\"1\") },",
                "failingAs(fun(_: Exception): Int = 0) { parse(\"1\") },",
            ),
            byRule["FallbackWithoutCause"].orEmpty(),
        )
        assertEquals(
            listOf("} catch (swallowed: IllegalStateException) {"),
            byRule["SwallowedException"].orEmpty(),
        )
    }

    private fun flowFallbackSource() {
        project.source("main", "Fallbacks", """
            package app
            import kotlinx.coroutines.flow.Flow
            import kotlinx.coroutines.flow.FlowCollector
            import kotlinx.coroutines.flow.catch
            import kotlinx.coroutines.flow.emitAll
            import kotlinx.coroutines.flow.flow
            import kotlinx.coroutines.flow.flowOf
            import kotlinx.coroutines.flow.catch as recovering

            fun log(cause: Throwable) = println(cause)
            class Wrapped(cause: Throwable) : Exception(cause)
            fun fallback(cause: Throwable) = cause.message.orEmpty()
            fun parse(text: String) = text.toInt()

            suspend fun <T> failingAs(failed: (Exception) -> T, work: suspend () -> T): T = try {
                work()
            } catch (error: Exception) {
                failed(error)
            }
            suspend fun <T> failingAs(failed: T, work: suspend () -> T): T = try {
                work()
            } catch (ignored: Exception) {
                failed
            }

            fun flows(names: Flow<String>, other: FlowCollector<String>) = listOf(
                names.catch { emit("none") },
                names.catch { _ -> emitAll(flowOf("none")) },
                names.recovering { emit("none") },
                names.catch { cause -> log(cause); emit("none") },
                names.catch { emit(it.message.orEmpty()) },
                names.catch { throw Wrapped(it) },
                names.catch { cause -> listOf(1).forEach { emit(it.toString()) } },
                names.catch { flow<String> { emit("inner") } },
                names.catch { other.emit("other") },
                names.catch { this.emit("qualified") },
                names.catch { flow<String> { this@catch.emit("outer") } },
                names.catch { this.emitAll(flowOf("qualifiedAll")) },
                names.catch { },
                names.catch(recover),
            )
            val recover: suspend FlowCollector<String>.(Throwable) -> Unit = { emit(fallback(it)) }
        """)
    }

    private fun resultAndCatchSource() {
        project.source("main", "ResultAndCatchFallbacks", """
            package app

            fun results(text: String): List<Any?> = listOf(
                runCatching { parse(text) }.getOrNull(),
                runCatching { parse(text) }.getOrDefault(0),
                (text.runCatching { parse(this) }).getOrElse { 0 },
                runCatching { parse(text) }.getOrElse(fun(_: Throwable): Int = 0),
                runCatching { parse(text) }.getOrElse(fun(cause: Throwable): Int { log(cause); return 0 }),
                runCatching { parse(text) }.getOrElse(fun(cause: Throwable): Any = cause),
                runCatching { parse(text) }.getOrElse { cause -> log(cause); 0 },
                runCatching { parse(text) }.getOrElse(::fallback),
                runCatching { parse(text) }.onFailure(::log).getOrNull(),
                mapOf(1 to 2).getOrElse(1) { 0 },
                listOf(1).getOrNull(0),
            )

            fun tryCatches(text: String): List<Int> = listOf(
                try {
                    parse(text)
                } catch (swallowed: IllegalStateException) {
                    0
                },
                try {
                    parse(text)
                } catch (logged: IllegalStateException) {
                    log(logged)
                    0
                },
                try {
                    parse(text)
                } catch (wrapped: IllegalStateException) {
                    throw Wrapped(wrapped)
                },
                try {
                    parse(text)
                } catch (rethrown: IllegalStateException) {
                    throw rethrown
                },
            )

            suspend fun helpers(): List<Int> = listOf(
                failingAs(0) { parse("1") },
                failingAs({ 0 }) { parse("1") },
                failingAs(fun(_: Exception): Int = 0) { parse("1") },
                failingAs(fun(cause: Exception): Int { log(cause); return 0 }) { parse("1") },
                failingAs({ log(it); 0 }) { parse("1") },
            )
        """)
    }
}
