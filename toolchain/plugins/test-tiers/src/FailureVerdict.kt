package dev.marzahn.conventions.toolchain.tiers

import dev.marzahn.conventions.testing.selection.ChangeReachesTest
import dev.marzahn.conventions.testing.selection.FailedTestClass
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class Verdict(val failures: List<JudgedTest>)

@Serializable
private data class JudgedTest(val test: String, val reachable: Boolean, val message: String)

internal class FailureVerdict(projectDirectory: File) {
    private val file = projectDirectory.resolve("build/flaky-tests/verdict.json")

    fun forgetLastRun() {
        file.delete()
    }

    fun write(failures: List<FailedTestClass>) {
        val judgedTests = failures.groupBy { it.testClass.name }.toSortedMap().map { (name, ofEachProcess) ->
            JudgedTest(
                test = name,
                reachable = ofEachProcess.any { it.reached != ChangeReachesTest.NO },
                message = ofEachProcess.map { it.message }.distinct().joinToString("\n"),
            )
        }
        file.parentFile.mkdirs()
        file.writeText(Json.encodeToString(Verdict(judgedTests)))
        if (failures.isNotEmpty()) {
            println("${describe(failures)}\nWhich of them the change can reach is in $file, and decides if they count.")
        }
    }
}

internal fun failIfAny(failures: List<FailedTestClass>) = check(failures.isEmpty()) { describe(failures) }

internal fun describe(failures: List<FailedTestClass>): String =
    failures
        .map { (testClass, _, message) ->
            "  ${testClass.module}: ${testClass.name}\n${message.prependIndent("    ")}"
        }
        .distinct()
        .joinToString("\n", prefix = "These tests failed:\n")
