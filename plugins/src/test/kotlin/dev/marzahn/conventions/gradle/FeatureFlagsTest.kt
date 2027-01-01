package dev.marzahn.conventions.gradle

import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.spi.ToolProvider
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

@Category(SampleBuilds::class)
class FeatureFlagsTest {
    @get:Rule
    val dir = TemporaryFolder()

    private val codeByChannelArgument = mapOf(
        CANARY to setOf("canary code", "released code"),
        "-PconventionsChannel=nightly" to setOf("nightly code", "released code"),
        RELEASE to setOf("released code"),
        null to setOf("released code"),
        "-PconventionsChannel=debug" to ALL_CODE,
    )

    @Test
    fun `a JVM module compiles the flagged code of its channel and passes fastCheck`() {
        val sample = flaggedSample("conventions.kotlin-jvm", "", "src/main/kotlin")

        assertCompiledPerChannel(sample, "classes") { compiledCode() }
        assertPassesFastCheck(sample)
    }

    @Test
    fun `a KMP library compiles the flagged code of its channel and passes fastCheck`() {
        val sample = flaggedSample(
            "conventions.kmp-library",
            """
            kotlin {
                android {
                    namespace = "sample.library"
                }
            }
            """,
            "src/commonMain/kotlin",
        )

        assertCompiledPerChannel(sample, "compileKotlinJvm") { compiledCode() }
        dir.root.resolve("build/classes").deleteRecursively()
        assertCompiledPerChannel(sample, "compileAndroidMain") { compiledCode() }
        assertPassesFastCheck(sample)
    }

    @Test
    fun `an Android release compiles the flagged code of its channel, and a debug build all of it`() {
        val sample = flaggedSample("conventions.android-app", ANDROID_NAMESPACE, "src/main/kotlin")
        sample.write("src/main/AndroidManifest.xml", "<manifest />")

        assertCompiledPerChannel(sample, "compileReleaseKotlin", "compileDebugKotlin") {
            assertEquals(ALL_CODE, compiledCode { "debug" in it.invariantSeparatorsPath })
            compiledCode { "release" in it.invariantSeparatorsPath }
        }
        assertPassesFastCheck(sample)
    }

    @Test
    fun `a flagged-off branch leaves its method, in the flags' module and in one that reads them`() {
        val sample = twoModuleSample()
        val modules = listOf("build", "flags/build")

        modules.forEach { module ->
            sample.run("classes")
            assertHasNoFlaggedCode(publicMethodsOfReader(module))

            sample.run("classes", CANARY)
            val onCanary = publicMethodsOfReader(module)
            assertContains(onCanary, "String branch code")
            assertContains(onCanary, "Method later:")

            sample.run("classes")
            assertHasNoFlaggedCode(publicMethodsOfReader(module))
        }
    }

    @Test
    fun `a minified Android release has no trace of a flagged-off branch, its lambda or its class`() {
        val buildScript = APPLY_FEATURE_FLAGS + ANDROID_NAMESPACE.trimIndent()
        val sample = SampleBuild(dir.root, "conventions.android-app", buildScript)
        sample.write("features.toml", """NEW_PLAYER = ["canary"]""")
        sample.write("src/main/AndroidManifest.xml", APPLICATION_MANIFEST)
        sample.write("src/main/kotlin/sample/app/SampleApplication.kt", APPLICATION)

        sample.run("minifyReleaseWithR8")
        assertEquals(setOf("kept code"), minifiedCode())

        sample.run("minifyReleaseWithR8", CANARY)
        assertEquals(setOf("kept code", "branch code", "lambda code", "class code"), minifiedCode())
    }

    @Test
    fun `a removed flag fails the incremental build of another module that reads it`() {
        val sample = twoModuleSample()
        sample.run("classes")

        sample.write("flags/features.toml", """OTHER = ["canary"]""")
        val result = sample.runAndFail("classes")

        assertContains(result.output, "Unresolved reference 'NEW_PLAYER'")
    }

    @Test
    fun `a wrong channel or a malformed features file fails naming the value or line and what is allowed`() {
        val sample = flaggedSample("conventions.kotlin-jvm", "", "src/main/kotlin")
        fun failure(vararg arguments: String) = sample.runAndFail("generateFeatures", *arguments).output

        failure("-PconventionsChannel=beta").let { output ->
            assertContains(output, "Unknown channel \"beta\" in the Gradle property conventionsChannel")
            assertContains(output, "allowed: canary, nightly, release, debug")
        }
        mapOf(
            """NEW_PLAYER = ["canary", "beta"]""" to "unknown channel \"beta\"",
            """NEW_PLAYER = ["debug"]""" to "unknown channel \"debug\"",
            """NEW_PLAYER = [["canary"]]""" to "a channel of NEW_PLAYER is not a string",
            """NEW_PLAYER = "canary"""" to "NEW_PLAYER has no list of channels",
            """new-player = ["canary"]""" to "\"new-player\" is not a flag name",
            """OLD_PLAYER = ["canary"]""" to "OLD_PLAYER",
            """NEW_PLAYER = canary""" to "",
        ).forEach { (line, problem) ->
            sample.write("features.toml", "OLD_PLAYER = []\n$line")

            val output = failure()

            assertContains(output, Regex("features.toml, line 2: .*${Regex.escape(problem)}"))
            assertContains(output, "the channels are canary, nightly, release.")
        }
    }

    private fun flaggedSample(pluginId: String, buildScript: String, sources: String) =
        SampleBuild(dir.root, pluginId, APPLY_FEATURE_FLAGS + buildScript.trimIndent()).apply {
            write(
                "features.toml",
                """
                ON_IN_CANARY = ["canary"]
                ON_IN_NIGHTLY = ["nightly"]
                RELEASED = ["canary", "nightly", "release"]
                """,
            )
            write(
                "$sources/sample/Sample.kt",
                """
                package sample

                import dev.marzahn.conventions.features.Features

                fun sample() {
                    if (Features.ON_IN_CANARY) println("canary code")
                    if (Features.ON_IN_NIGHTLY) println("nightly code")
                    if (Features.RELEASED) println("released code")
                }
                """,
            )
        }

    private fun twoModuleSample() =
        SampleBuild(
            dir.root,
            "conventions.kotlin-jvm",
            """
            dependencies {
                implementation(project(":flags"))
            }
            """,
        ).apply {
            include("flags")
            write(
                "flags/build.gradle.kts",
                """
                plugins {
                    id("conventions.kotlin-jvm")
                    id("conventions.feature-flags")
                }
                """,
            )
            write("flags/features.toml", """NEW_PLAYER = ["canary"]""")
            write("src/main/kotlin/sample/Reader.kt", "package sample\n" + READER.trimIndent())
            write("flags/src/main/kotlin/sample/flags/Reader.kt", "package sample.flags\n" + READER.trimIndent())
        }

    private fun publicMethodsOfReader(moduleBuildDirectory: String): String {
        val reader = dir.root.resolve("$moduleBuildDirectory/classes").walk().single { it.name == "ReaderKt.class" }
        val output = StringWriter()
        ToolProvider.findFirst("javap").orElseThrow()
            .run(PrintWriter(output), PrintWriter(output), "-c", "-public", reader.path)
        return output.toString()
    }

    private fun assertHasNoFlaggedCode(methods: String) {
        assertContains(methods, "String kept code")
        assertEquals(emptyList(), FLAGGED_INSTRUCTION.findAll(methods).map { it.value }.toList())
    }

    private fun minifiedCode(): Set<String> =
        codeIn(dir.root.resolve("build/intermediates/dex/release").walk().filter { it.extension == "dex" })

    private fun assertCompiledPerChannel(
        sample: SampleBuild,
        vararg tasks: String,
        compiled: () -> Set<String>,
    ) {
        codeByChannelArgument.forEach { (channel, code) ->
            sample.run(*listOfNotNull(*tasks, channel).toTypedArray())
            assertEquals(code, compiled(), "Built with ${channel ?: "no channel"}")
        }
    }

    private fun assertPassesFastCheck(sample: SampleBuild) {
        listOf(CANARY, RELEASE).forEach { channel ->
            sample.run("fastCheck", channel)
            assertContains(sample.run("fastCheck", channel).output, "Reusing configuration cache.")
        }
    }

    private fun compiledCode(isIncluded: (File) -> Boolean = { true }): Set<String> =
        codeIn(dir.root.walk().filter { it.extension == "class" && isIncluded(it.relativeTo(dir.root)) })

    private fun codeIn(files: Sequence<File>): Set<String> =
        files.flatMap { file -> CODE_MARKER.findAll(file.readText(Charsets.ISO_8859_1)).map { it.value } }.toSet()

    private companion object {
        const val CANARY = "-PconventionsChannel=canary"
        const val RELEASE = "-PconventionsChannel=release"
        const val APPLY_FEATURE_FLAGS = """apply(plugin = "conventions.feature-flags")""" + "\n\n"
        val FLAGGED_INSTRUCTION = Regex("""String (?!kept).* code|Method (later|matches):.*|\bif\w*""")
        const val APPLICATION_MANIFEST = """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <application android:name=".SampleApplication" />
            </manifest>
            """
        const val APPLICATION = """
            package sample.app

            import android.app.Application
            import android.content.ComponentCallbacks
            import android.content.res.Configuration
            import dev.marzahn.conventions.features.Features

            class SampleApplication : Application() {
                override fun onCreate() {
                    super.onCreate()
                    println("kept code")
                    if (Features.NEW_PLAYER) {
                        println("branch code")
                        registerComponentCallbacks(NewPlayer { println("lambda code") })
                    }
                }
            }

            class NewPlayer(private val onChanged: () -> Unit) : ComponentCallbacks {
                override fun onConfigurationChanged(newConfig: Configuration) {
                    println("class code")
                    onChanged()
                }

                @Deprecated("Deprecated in Java")
                override fun onLowMemory() = Unit
            }
            """
        const val ANDROID_NAMESPACE = """
            android {
                namespace = "sample.app"
            }
            """
        val ALL_CODE = setOf("canary code", "nightly code", "released code")
        val CODE_MARKER = Regex("[a-z][a-z -]* code")
        const val READER = """
            import dev.marzahn.conventions.features.Features

            fun later(block: () -> Unit) = block()

            fun matches(block: () -> Boolean) = block()

            fun branch() {
                println("kept code")
                if (Features.NEW_PLAYER) {
                    println("branch code")
                    later { println("lambda code") }
                }
            }

            fun condition() = Features.NEW_PLAYER && matches {
                println("condition code")
                true
            }

            fun afterReturn() {
                if (!Features.NEW_PLAYER) return
                later { println("after return code") }
            }
            """
    }
}
