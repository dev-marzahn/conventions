package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

@Category(SampleBuilds::class)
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
    fun `an Android app applying only its plugin builds as version 0_0_0`() {
        sample("").run("assembleDebug")

        assertEquals(mapOf("sample-debug.apk" to AppVersion("0.0.0", 10_000)), builtVersions())
    }

    @Test
    fun `an Android app takes its version from the property, with a versionCode for each ABI`() {
        sample(SPLIT_BY_ABI).run("assembleDebug", "-PconventionsVersion=v102.11.0+5.abc1234")

        assertEquals(
            mapOf(
                "sample-universal-debug.apk" to AppVersion("102.11.0+5.abc1234", 102_120_000),
                "sample-armeabi-v7a-debug.apk" to AppVersion("102.11.0+5.abc1234", 102_120_001),
                "sample-x86-debug.apk" to AppVersion("102.11.0+5.abc1234", 102_120_002),
                "sample-arm64-v8a-debug.apk" to AppVersion("102.11.0+5.abc1234", 102_120_003),
                "sample-x86_64-debug.apk" to AppVersion("102.11.0+5.abc1234", 102_120_004),
            ),
            builtVersions(),
        )
    }

    @Test
    fun `an Android app keeps the version it sets itself, even with the shared versionCode`() {
        sample(
            SPLIT_BY_ABI +
                """

                android {
                    defaultConfig {
                        versionName = "own"
                        versionCode = 102_120_000
                    }
                }

                androidComponents {
                    onVariants(selector().withBuildType("release")) { variant ->
                        variant.outputs.forEachIndexed { index, output -> output.versionCode.set(100 + index) }
                    }
                }
                """.trimIndent(),
        ).run("assembleDebug", "assembleRelease", "-PconventionsVersion=102.11.0", environment = signingEnvironment())

        val (debug, release) = builtVersions().entries.partition { "debug" in it.key }
        assertEquals(List(5) { AppVersion("own", 102_120_000) }, debug.map { it.value })
        assertEquals(List(5) { AppVersion("own", 100 + it) }, release.map { it.value }.sortedBy { it.code })
    }

    @Test
    fun `a product flavor keeps the versionCode it sets, and one without gets the shared versionCode`() {
        sample(
            """
            android {
                flavorDimensions += "store"
                productFlavors {
                    create("own") {
                        dimension = "store"
                        versionCode = 7
                    }
                    create("shared") {
                        dimension = "store"
                    }
                }
            }
            """,
        ).run("assembleDebug", "-PconventionsVersion=102.11.0")

        assertEquals(
            mapOf(
                "sample-own-debug.apk" to AppVersion("102.11.0", 7),
                "sample-shared-debug.apk" to AppVersion("102.11.0", 102_120_000),
            ),
            builtVersions(),
        )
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

    private fun builtVersions(): Map<String, AppVersion> =
        dir.root.resolve("build/outputs/apk").walk()
            .filter { it.extension == "apk" }
            .associate { it.name to versionIn(it) }

    private companion object {
        val SPLIT_BY_ABI =
            """
            android {
                splits {
                    abi {
                        isEnable = true
                        reset()
                        include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
                        isUniversalApk = true
                    }
                }
            }
            """.trimIndent()
    }
}
