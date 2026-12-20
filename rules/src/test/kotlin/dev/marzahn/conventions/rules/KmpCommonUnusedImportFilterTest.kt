package dev.marzahn.conventions.rules

import dev.detekt.tooling.api.DetektCli
import dev.detekt.tooling.api.IssuesFound
import dev.detekt.tooling.api.UnexpectedError
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KmpCommonUnusedImportFilterTest {
    private val workspace = Files.createTempDirectory("kmp-unused-import").toFile()

    private fun runUnusedImport(
        sources: Map<String, String>,
        sharedRoots: List<String>,
    ): List<String> {
        val inputDir = workspace.resolve("project")
        val inputFiles = sources.map { (relativePath, content) ->
            inputDir.resolve(relativePath).apply {
                parentFile.mkdirs()
                writeText(content.trimIndent() + "\n")
            }
        }
        val rootsYaml = sharedRoots.joinToString("\n") { "    - '${it.replace("'", "''")}'" }
        val config = workspace.resolve("detekt.yml").apply {
            writeText(
                """
                style:
                  active: true
                  UnusedImport:
                    active: true
                conventions:
                  active: true
                  NewApi:
                    active: false
                  kmpSharedSourceRoots:
                $rootsYaml
                """.trimIndent() + "\n",
            )
        }
        val stdlib = File(Unit::class.java.protectionDomain.codeSource.location.toURI())
        val args = (
            inputFiles.flatMap { listOf("--input", it.path) } +
                listOf(
                    "--base-path",
                    inputDir.path,
                    "--config",
                    config.path,
                    "--analysis-mode",
                    "full",
                    "--classpath",
                    stdlib.path,
                )
            ).toTypedArray()
        val out = StringBuilder()
        val err = StringBuilder()
        val result = DetektCli.load().run(args, out, err)
        val cause = (result.error as? UnexpectedError)?.cause
        assertNull(result.error.takeUnless { it is IssuesFound }, "Unexpected error: ${result.error} cause=$cause")
        return requireNotNull(result.container).issues
            .filter { it.ruleInstance.id == "UnusedImport" }
            .map { "${it.location.path.fileName}:${it.message}" }
    }

    @Test
    fun `silences a shadowed extension import in a shared root while keeping unused and unrelated imports`() {
        val findings = runUnusedImport(
            sources = mapOf(
                "src/lib/kotlin/lib/Api.kt" to LIB_API,
                "src/commonMain/kotlin/sample/CommonUsed.kt" to """
                    package sample

                    import lib.Dispatchers
                    import lib.IO

                    fun io(): String = Dispatchers.IO
                """,
                "src/commonMain/kotlin/sample/CommonUnusedShadowed.kt" to """
                    package sample

                    import lib.IO

                    class Unused
                """,
                "src/commonMain/kotlin/sample/CommonUnrelatedExtension.kt" to """
                    package sample

                    import lib.Job
                    import lib.cancel

                    fun stop(job: Job) = job.cancel()
                """,
                "src/jvmMain/kotlin/sample/PlatformUsed.kt" to """
                    package sample

                    import lib.Dispatchers
                    import lib.IO

                    fun platformIo(): String = Dispatchers.IO
                """,
            ),
            sharedRoots = listOf("src/commonMain/kotlin"),
        )

        assertEquals(
            setOf(
                "CommonUnusedShadowed.kt:The import 'lib.IO' is unused.",
                "CommonUnrelatedExtension.kt:The import 'lib.cancel' is unused.",
                "PlatformUsed.kt:The import 'lib.IO' is unused.",
            ),
            findings.toSet(),
        )
    }

    @Test
    fun `matches a shared root outside the module without affecting platform files`() {
        val findings = runUnusedImport(
            sources = mapOf(
                "src/lib/kotlin/lib/Api.kt" to LIB_API,
                "../shared/kotlin/sample/ExternalCommon.kt" to """
                    package sample

                    import lib.Dispatchers
                    import lib.IO

                    fun externalIo(): String = Dispatchers.IO
                """,
                "src/jvmMain/kotlin/sample/JvmFile.kt" to """
                    package sample

                    import lib.Dispatchers
                    import lib.IO

                    fun jvmIo(): String = Dispatchers.IO
                """,
            ),
            sharedRoots = listOf("../shared/kotlin"),
        )

        assertEquals(
            listOf("JvmFile.kt:The import 'lib.IO' is unused."),
            findings,
        )
    }

    @Test
    fun `resolves a shared source root reached through a symlink`() {
        val realSharedRoot = workspace.resolve("real-shared/kotlin").apply { mkdirs() }
        val symlinkRoot = workspace.resolve("project/src/commonMain/kotlin")
        symlinkRoot.parentFile.mkdirs()
        Files.createSymbolicLink(symlinkRoot.toPath(), realSharedRoot.toPath())

        val findings = runUnusedImport(
            sources = mapOf(
                "src/lib/kotlin/lib/Api.kt" to LIB_API,
                "src/commonMain/kotlin/sample/LinkedCommon.kt" to """
                    package sample

                    import lib.Dispatchers
                    import lib.IO

                    fun linkedIo(): String = Dispatchers.IO
                """,
                "src/jvmMain/kotlin/sample/JvmFile.kt" to """
                    package sample

                    import lib.Dispatchers
                    import lib.IO

                    fun jvmIo(): String = Dispatchers.IO
                """,
            ),
            sharedRoots = listOf("src/commonMain/kotlin"),
        )

        assertEquals(
            listOf("JvmFile.kt:The import 'lib.IO' is unused."),
            findings,
        )
    }

    private companion object {
        const val LIB_API = """
            package lib

            object Dispatchers {
                val IO: String = "io"
            }

            @Deprecated(level = DeprecationLevel.HIDDEN, message = "Binary compatibility")
            val Dispatchers.IO: String get() = IO

            interface Context
            interface Job : Context {
                fun cancel()
            }

            fun Context.cancel() = Unit
            fun Job.cancel(message: String) = Unit
        """
    }
}
