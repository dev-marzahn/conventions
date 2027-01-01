package dev.marzahn.conventions.toolchain.tiers

import dev.marzahn.conventions.testing.selection.FailedTestClass
import dev.marzahn.conventions.testing.selection.ModuleTestClass
import dev.marzahn.conventions.testing.selection.TestClassSpan
import dev.marzahn.conventions.testing.selection.TestProcessResults
import dev.marzahn.conventions.testing.selection.TimeSpan
import java.io.File

private val FAKE_CLI = """
    #!/bin/sh
    echo "${'$'}@" >>commands.txt
    case "${'$'}1 ${'$'}2" in
      'show modules') cat modules.txt ;;
      'show checks') cat checks.txt ;;
      test*) cp -R records/. "${'$'}CONVENTIONS_TEST_RESULTS" ;;
    esac
    ! grep -qx "${'$'}1" failing.txt
""".trimIndent()

internal class FakeProject(private val directory: File) {
    private val records = directory.resolve("records").apply { mkdirs() }
    val project = TieredProject(directory, directory.resolve("build/output"))

    val commands: List<String>
        get() = directory.resolve("commands.txt").readLines().filterNot { it.startsWith("show") }

    init {
        write("kotlin", FAKE_CLI).setExecutable(true)
        write("checks.txt", "detekt:detekt\nlint\ntests")
        write("failing.txt", "")
        write(
            "modules.txt",
            """
            ╭────────┬─────────────────────╮
            │ Name   │ Platforms           │
            ├────────┼─────────────────────┤
            │ app    │ ANDROID             │
            ├────────┼─────────────────────┤
            │ shared │ JVM                 │
            │        │ ANDROID             │
            │        │ IOS_SIMULATOR_ARM64 │
            ╰────────┴─────────────────────╯
            """.trimIndent(),
        )
        listOf("sharedjvmTest", "sharedandroidTestdebug").forEach {
            write("build/artifacts/CompiledJvmArtifact/$it/kotlin-output/SharedTest.class", "")
        }
        directory.resolve("build/artifacts/CompiledJvmArtifact/appandroidTestdebug/kotlin-output").mkdirs()
    }

    fun write(path: String, text: String): File =
        directory.resolve(path).apply { parentFile.mkdirs() }.apply { writeText(text) }

    fun printWarningsAbove(path: String) {
        val output = directory.resolve(path)
        output.writeText(
            """
            |WARN  http:// repositories are not secure and should not be used: http://127.0.0.1:8080
            |    ╭─ WEAK WARNING: The root module is included by default
            |    │ → project.yaml:2:5
            |    │
            |  2 │   - ./
            |    │     ⌃⌃
            |    ╰─
            |
            """.trimMargin() + output.readText(),
        )
    }

    fun fail(vararg cliCommands: String) {
        write("failing.txt", cliCommands.joinToString("\n"))
    }

    fun record(module: String, classes: List<String> = emptyList(), failures: List<FailedTestClass> = emptyList()) {
        val spans = classes.map { TestClassSpan(ModuleTestClass(module, it), TimeSpan(0, 1)) }
        TestProcessResults(records, module).write(spans, failures)
    }

    fun recordUnfinished(module: String) {
        TestProcessResults(records, module)
    }

    fun commitAsDefaultBranch() {
        listOf(
            "init --quiet",
            "-c user.name=Sample -c user.email=sample@example.com commit --quiet --allow-empty --message base",
            "update-ref refs/remotes/origin/HEAD HEAD",
        ).forEach { arguments ->
            val git = ProcessBuilder(listOf("git") + arguments.split(' ')).directory(directory).inheritIO().start()
            check(git.waitFor() == 0) { "git $arguments failed" }
        }
    }
}
