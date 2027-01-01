package dev.marzahn.conventions.gradle

import java.io.DataInputStream
import java.io.File
import kotlin.test.assertTrue
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner

internal val checkoutRepository: File
    get() = File(propertyOfTestTask("conventions.checkoutRepository"))

private fun propertyOfTestTask(name: String): String =
    requireNotNull(System.getProperty(name)) {
        "System property $name is unset: run through ./gradlew :plugins:sampleBuildTest, " +
            "which takes the test classes marked @Category(SampleBuilds::class)."
    }

class SampleBuild private constructor(
    private val dir: File,
    settingsScript: String,
    buildScript: String,
) {
    constructor(
        dir: File,
        pluginId: String,
        buildScript: String,
        catalogPlugins: List<String> = emptyList(),
    ) : this(
        dir = dir,
        settingsScript = defaultSettings(),
        buildScript = buildString {
            appendLine("plugins {")
            (listOf(pluginRequest(pluginId)) + catalogPlugins.map { "alias(conventions.plugins.$it)" })
                .forEach(::appendLine)
            appendLine("}")
            appendLine()
            append(buildScript.trimIndent())
        },
    )

    init {
        val metaspace = propertyOfTestTask("conventions.sampleBuildDaemonMetaspace")
        write("gradle.properties", "org.gradle.jvmargs=-Xmx2g -XX:MaxMetaspaceSize=$metaspace")
        write("settings.gradle.kts", settingsScript)
        write("build.gradle.kts", buildScript)
    }

    fun include(vararg modules: String) {
        val includes = buildString { modules.forEach { appendLine("""include("$it")""") } }
        dir.resolve("settings.gradle.kts").appendText(includes)
    }

    fun write(path: String, text: String) {
        dir.resolve(path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    fun read(path: String): String = dir.resolve(path).readText()

    fun writeKotlinClass(sourceDirectory: String, name: String) {
        write(
            "$sourceDirectory/sample/$name.kt",
            """
            package sample

            class $name
            """,
        )
    }

    fun run(vararg tasks: String, environment: Map<String, String?> = emptyMap()): BuildResult =
        runner(tasks, environment).build()

    fun runAndFail(vararg tasks: String, environment: Map<String, String?> = emptyMap()): BuildResult =
        runner(tasks, environment).buildAndFail()

    fun testsRunBy(testTask: String, moduleDirectory: String = ""): Set<String> =
        dir.resolve(moduleDirectory).resolve("build/test-results/$testTask").walk()
            .filter { it.isFile && it.extension == "xml" }
            .flatMap { TEST_CASE.findAll(it.readText()).map { match -> match.groupValues[1] } }
            .toSet()

    private fun runner(tasks: Array<out String>, environment: Map<String, String?>): GradleRunner =
        GradleRunner.create()
            .withProjectDir(dir)
            .apply {
                if (environment.isNotEmpty()) {
                    withEnvironment(mergedEnvironment(environment))
                }
            }
            .withArguments(*tasks, "--stacktrace", "--configuration-cache", "--no-watch-fs")
            .forwardOutput()

    private fun mergedEnvironment(overrides: Map<String, String?>): Map<String, String> =
        buildMap {
            putAll(System.getenv())
            overrides.forEach { (key, value) ->
                if (value == null) remove(key) else put(key, value)
            }
        }

    fun classFileJavaVersions(className: String): Set<Int> {
        val classFiles = dir.resolve("build").walk().filter { it.name == "$className.class" }.toList()
        assertTrue(classFiles.isNotEmpty(), "No $className.class under ${dir.resolve("build")}")
        return classFiles.map(::javaVersionOf).toSet()
    }

    private fun javaVersionOf(classFile: File): Int =
        DataInputStream(classFile.inputStream().buffered()).use { input ->
            input.readInt()
            input.readUnsignedShort()
            input.readUnsignedShort() - CLASS_FILE_VERSION_OF_JAVA_ZERO
        }

    companion object {
        private const val CLASS_FILE_VERSION_OF_JAVA_ZERO = 44
        private val TEST_CASE = Regex("""<testcase name="(\w+)(?:\(\))?(?:\[\w+])?"""")

        fun withScripts(dir: File, settingsScript: String, buildScript: String): SampleBuild =
            SampleBuild(dir, settingsScript, buildScript)

        fun pluginRequest(pluginId: String): String = """id("$pluginId") version "$CONVENTIONS_VERSION""""

        private fun defaultSettings() =
            """
            pluginManagement {
                repositories {
                    maven("${checkoutRepository.toURI()}") {
                        content { includeGroup("$CONVENTIONS_GROUP") }
                    }
                    google()
                    mavenCentral()
                    gradlePluginPortal()
                }
                resolutionStrategy {
                    eachPlugin {
                        if (requested.id.namespace == "conventions") {
                            useModule("$CONVENTIONS_GROUP:plugins:" + requested.version)
                        }
                    }
                }
            }

            dependencyResolutionManagement {
                repositories {
                    maven("${checkoutRepository.toURI()}") {
                        content { includeGroup("$CONVENTIONS_GROUP") }
                    }
                    google()
                    mavenCentral()
                }
                versionCatalogs {
                    create("conventions") {
                        from("$CONVENTIONS_GROUP:catalog:$CONVENTIONS_VERSION")
                    }
                }
            }

            rootProject.name = "sample"
            """
    }
}
