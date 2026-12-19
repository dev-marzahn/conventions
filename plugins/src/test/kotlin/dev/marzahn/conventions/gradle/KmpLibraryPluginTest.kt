package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.rules.TemporaryFolder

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
}
