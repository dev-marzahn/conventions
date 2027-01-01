package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

@Category(SampleBuilds::class)
class KmpLibraryPluginTest {
    @get:Rule
    val dir = TemporaryFolder()

    private fun sample(buildScript: String, catalogPlugins: List<String> = emptyList()) =
        SampleBuild(
            dir.root,
            "conventions.kmp-library",
            """
            kotlin {
                android {
                    namespace = "sample.library"
                }
            }

            """.trimIndent() + buildScript.trimIndent(),
            catalogPlugins,
        ).apply {
            writeKotlinClass("src/commonMain/kotlin", "Sample")
            write(
                "src/jvmSharedMain/kotlin/sample/SampleFile.kt",
                """
                package sample

                fun sampleFile(): java.io.File = java.io.File("sample")
                """,
            )
        }

    @Test
    fun `a KMP library applying only its plugin builds for the JVM and Android`() {
        sample("").run("assemble")
    }

    @Test
    fun `the catalog's Koin compiler plugin compiles under warnings as errors`() {
        val sample = sample(
            """
            kotlin {
                sourceSets.commonMain.dependencies {
                    implementation(conventions.koin.core)
                }
            }
            """,
            catalogPlugins = listOf("koin.compiler"),
        )

        sample.run("compileKotlinJvm", "compileAndroidMain")
    }

    @Test
    fun `a KMP library compiles for the JVM target and SDK levels it sets`() {
        val sample = sample(
            """
            kotlin {
                jvm {
                    compilerOptions {
                        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21
                    }
                }
                android {
                    compileSdk = 36
                    minSdk = 31
                    compilerOptions {
                        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21
                    }
                }
            }

            androidComponents {
                finalizeDsl {
                    println("compileSdk=${'$'}{it.compileSdk} minSdk=${'$'}{it.minSdk}")
                }
            }
            """,
        )

        val result = sample.run("compileKotlinJvm", "compileAndroidMain")

        assertContains(result.output, "compileSdk=36 minSdk=31")
        assertEquals(setOf(21), sample.classFileJavaVersions("Sample"))
    }

    @Test
    fun `a body edit in common code compiles it in full for the JVM and Android`() {
        assertEquals(FULL_REBUILD, sample("").filesRecompiledAfterCommonBodyEdit())
    }

    @Test
    fun `common code compiles in full when Kotlin's own default turns incremental compilation on`() {
        val sample = sample("").apply { turnOnInGradleProperties(KOTLIN_DEFAULT_OF_INCREMENTAL_COMMON_CODE) }

        assertEquals(FULL_REBUILD, sample.filesRecompiledAfterCommonBodyEdit())
    }

    @Test
    fun `a common body edit recompiles only its file when gradle properties turn incremental compilation on`() {
        val sample = sample("").apply { turnOnInGradleProperties(INCREMENTAL_COMMON_CODE) }

        assertEquals(ONLY_THE_EDITED_FILE, sample.filesRecompiledAfterCommonBodyEdit())
    }

    @Test
    fun `a common body edit recompiles only its file when local properties turn incremental compilation on`() {
        val sample = sample("").apply { write("local.properties", "$INCREMENTAL_COMMON_CODE=true") }

        assertEquals(ONLY_THE_EDITED_FILE, sample.filesRecompiledAfterCommonBodyEdit())
    }

    @Test
    fun `a common body edit recompiles only its file when the build script turns incremental compilation on`() {
        val sample = sample("""extra["$INCREMENTAL_COMMON_CODE"] = "true"""")

        assertEquals(ONLY_THE_EDITED_FILE, sample.filesRecompiledAfterCommonBodyEdit())
    }

    @Test
    fun `an incremental common edit that breaks its JVM and Android callers fails both compiles`() {
        val sample = sample("").apply {
            turnOnInGradleProperties(INCREMENTAL_COMMON_CODE)
            writeFunction(GREETING, """fun greeting(): String = "hello"""")
            writeFunction("src/jvmMain/kotlin/sample/JvmCaller.kt", "fun onJvm(): Int = greeting().length")
            writeFunction("src/androidMain/kotlin/sample/AndroidCaller.kt", "fun onAndroid(): Int = greeting().length")
            run("compileKotlinJvm", "compileAndroidMain")
        }

        sample.writeFunction(GREETING, "fun greeting(): Int = 1")
        val result = sample.runAndFail("compileKotlinJvm", "compileAndroidMain", "--continue")

        assertContains(result.output, "JvmCaller.kt:3")
        assertContains(result.output, "AndroidCaller.kt:3")
    }

    private fun SampleBuild.turnOnInGradleProperties(property: String) {
        write("gradle.properties", read("gradle.properties") + "$property=true")
    }

    private fun SampleBuild.writeFunction(path: String, function: String) {
        write(path, "package sample\n\n$function")
    }

    private fun SampleBuild.filesRecompiledAfterCommonBodyEdit(): Map<String, Set<String>> {
        writeFunction(GREETING, """fun greeting(): String = "hello"""")
        run("compileKotlinJvm", "compileAndroidMain")
        writeFunction(GREETING, """fun greeting(): String = "goodbye"""")
        run("compileKotlinJvm", "compileAndroidMain", "-Pkotlin.build.report.output=file")

        val report = dir.root.resolve("build/reports/kotlin-build").listFiles().orEmpty().single().readText()
        return COMPILE_TASK.findAll(report).associate { task ->
            val (name, log) = task.destructured
            name to INCREMENTALLY_COMPILED_FILE.findAll(log).map { it.groupValues[1] }.toSet()
        }
    }

    private companion object {
        const val INCREMENTAL_COMMON_CODE = "kotlin.jvm.enableIncrementalCompilationOfCommonSources"
        const val KOTLIN_DEFAULT_OF_INCREMENTAL_COMMON_CODE =
            "kotlin.internal.incremental.enableUnsafeOptimizationsForMultiplatform"
        const val GREETING = "src/commonMain/kotlin/sample/Greeting.kt"
        val FULL_REBUILD = mapOf("compileKotlinJvm" to emptySet<String>(), "compileAndroidMain" to emptySet())
        val ONLY_THE_EDITED_FILE = FULL_REBUILD.mapValues { setOf(GREETING) }
        val COMPILE_TASK = Regex("""Task ':(compile\w+)' finished(.*?)(?=\nTask '|\z)""", RegexOption.DOT_MATCHES_ALL)
        val INCREMENTALLY_COMPILED_FILE = Regex("""(\S+\.kt) <- """)
    }
}
