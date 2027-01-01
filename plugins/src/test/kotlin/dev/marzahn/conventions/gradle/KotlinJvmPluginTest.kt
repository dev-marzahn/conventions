package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

@Category(SampleBuilds::class)
class KotlinJvmPluginTest {
    @get:Rule
    val dir = TemporaryFolder()

    private fun sample(buildScript: String = "") =
        SampleBuild(dir.root, "conventions.kotlin-jvm", buildScript).apply {
            writeKotlinClass("src/main/kotlin", "Sample")
            write(
                "src/main/java/sample/JavaSample.java",
                """
                package sample;

                class JavaSample {}
                """,
            )
        }

    @Test
    fun `a JVM module applying only its plugin builds`() {
        sample().run("build")
    }

    @Test
    fun `a JVM module compiles Kotlin and Java for the JVM target it sets`() {
        val sample = sample(
            """
            kotlin {
                compilerOptions {
                    jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21
                }
            }
            """,
        )

        sample.run("classes")

        assertEquals(setOf(21), sample.classFileJavaVersions("Sample"))
        assertEquals(setOf(21), sample.classFileJavaVersions("JavaSample"))
    }
}
