package dev.marzahn.conventions.gradle

import java.io.DataInputStream
import java.io.File
import kotlin.test.assertTrue
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner

class SampleBuild(private val dir: File, pluginId: String, buildScript: String) {
    private val version = requireNotNull(System.getProperty("conventions.version")) {
        "System property conventions.version is unset: run the samples through ./gradlew :plugins:test, which sets it."
    }

    init {
        write("settings.gradle.kts", settings())
        write(
            "build.gradle.kts",
            """
            plugins {
                id("$pluginId") version "$version"
            }

            """.trimIndent() + buildScript.trimIndent(),
        )
    }

    fun write(path: String, text: String) {
        dir.resolve(path).apply { parentFile.mkdirs() }.writeText(text.trimIndent())
    }

    fun writeKotlinClass(sourceDirectory: String, name: String) {
        write(
            "$sourceDirectory/sample/$name.kt",
            """
            package sample

            class $name
            """,
        )
    }

    fun run(vararg tasks: String): BuildResult =
        GradleRunner.create()
            .withProjectDir(dir)
            .withArguments(*tasks, "--stacktrace")
            .forwardOutput()
            .build()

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

    private fun settings() =
        """
        pluginManagement {
            repositories {
                mavenLocal {
                    content { includeGroup("$GROUP") }
                }
                google()
                mavenCentral()
                gradlePluginPortal()
            }
            resolutionStrategy {
                eachPlugin {
                    if (requested.id.namespace == "conventions") {
                        useModule("$GROUP:plugins:${'$'}{requested.version}")
                    }
                }
            }
        }

        dependencyResolutionManagement {
            repositories {
                google()
                mavenCentral()
            }
        }

        rootProject.name = "sample"
        """

    private companion object {
        const val GROUP = "com.github.dev-marzahn.conventions"
        const val CLASS_FILE_VERSION_OF_JAVA_ZERO = 44
    }
}
