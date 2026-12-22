package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class AndroidAppPluginTest {
    @get:Rule
    val dir = TemporaryFolder()

    private fun sample(buildScript: String) =
        SampleBuild(
            dir.root,
            "conventions.android-app",
            """
            android {
                namespace = "sample.app"
            }

            """.trimIndent() + buildScript.trimIndent(),
        ).apply {
            write("src/main/AndroidManifest.xml", "<manifest />")
            writeKotlinClass("src/main/kotlin", "Sample")
        }

    @Test
    fun `an Android app applying only its plugin builds`() {
        sample("").run("assembleDebug")
    }

    @Test
    fun `an Android app builds with the catalog's Coil and Compose at the shared compile SDK`() {
        sample(
            """
            dependencies {
                implementation(conventions.coil.compose)
            }
            """,
        ).run("assembleDebug")
    }

    @Test
    fun `an Android app compiles for the JVM target and SDK levels it sets`() {
        val sample = sample(
            """
            android {
                compileSdk = 36
                defaultConfig {
                    minSdk = 31
                    targetSdk = 36
                }
                compileOptions {
                    sourceCompatibility = JavaVersion.VERSION_21
                    targetCompatibility = JavaVersion.VERSION_21
                }
            }

            androidComponents {
                finalizeDsl {
                    println(
                        "compileSdk=${'$'}{it.compileSdk}.${'$'}{it.compileSdkMinor} " +
                            "minSdk=${'$'}{it.defaultConfig.minSdk} " +
                            "targetSdk=${'$'}{it.defaultConfig.targetSdk}",
                    )
                }
            }
            """,
        )

        val result = sample.run("compileDebugKotlin")

        assertContains(result.output, "compileSdk=36.null minSdk=31 targetSdk=36")
        assertEquals(setOf(21), sample.classFileJavaVersions("Sample"))
    }
}
