package dev.marzahn.conventions.gradle

import kotlin.test.assertContains
import kotlin.test.assertEquals
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

@Category(SampleBuilds::class)
class CopyPasteTest {
    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun `both checks name duplicates and a baseline only accepts existing copies`() {
        val sample = SampleBuild(dir.root, "conventions.kotlin-jvm", "")
        val source = "fun total(values: List<Int>) = values.filter { it > 0 }.map { it * it }.sum()"
        sample.write("src/main/kotlin/First.kt", "package first\n$source")
        sample.write("src/main/kotlin/Second.kt", "package second\n$source")
        for (task in listOf("fastCheck", "check")) {
            val result = sample.runAndFail(task)
            assertEquals(TaskOutcome.FAILED, result.task(":cpdCheck")?.outcome, result.output)
            assertContains(result.output, "First.kt:2")
            assertContains(result.output, "Second.kt:2")
        }
        sample.run("cpdBaseline")
        sample.write("src/main/kotlin/First.kt", "package first\n\n$source")
        sample.run("cpdCheck")
        sample.write("src/main/kotlin/First.kt", "package first\n$source\nobject Extra { $source }")
        assertContains(sample.runAndFail("cpdCheck").output, "First.kt:3")
        sample.write("src/main/kotlin/First.kt", "package first\n$source")
        sample.write("src/main/kotlin/Third.kt", "package third\n$source")
        assertContains(sample.runAndFail("cpdCheck").output, "Third.kt:2")
    }

    private val expression = "values.filter { it > 0 }.map { it * it }.sum()"

    private fun duplicateExpressions(): SampleBuild {
        val sample = SampleBuild(dir.root, "conventions.kotlin-jvm", "")
        sample.write("src/main/kotlin/A.kt", "fun first(values: List<Int>) = $expression + 1")
        sample.write("src/main/kotlin/B.kt", "fun second(values: List<Int>) = $expression - 2")
        return sample
    }

    @Test
    fun `editing outside a match on its first line preserves the baseline`() {
        val sample = duplicateExpressions()
        sample.run("cpdBaseline")
        sample.write("src/main/kotlin/0Unrelated.kt", "class Unrelated")
        sample.write("src/main/kotlin/A.kt", "fun renamed(values: List<Int>) = $expression + 1")
        sample.run("cpdCheck")
    }

    @Test
    fun `extending a copy on the same line fails verification`() {
        val sample = duplicateExpressions()
        sample.run("cpdBaseline")
        sample.write("src/main/kotlin/B.kt", "fun second(values: List<Int>) = $expression + 1")
        assertContains(sample.runAndFail("cpdCheck").output, "B.kt:1")
    }

    @Test
    fun `verification reads a baseline requested in the same build`() {
        duplicateExpressions().run("cpdCheck", "cpdBaseline")
    }

    @Test
    fun `main Kotlin roots include custom directories but not resources`() {
        val script = """kotlin.sourceSets.main { kotlin.srcDir("src/shared/kotlin") }"""
        val sample = SampleBuild(dir.root, "conventions.kotlin-jvm", script)
        sample.write("src/main/kotlin/A.kt", "fun first(values: List<Int>) = $expression")
        sample.write("src/shared/kotlin/B.kt", "fun second(values: List<Int>) = $expression")
        assertContains(sample.runAndFail("cpdCheck").output, "src/shared/kotlin/B.kt:1")
        sample.write("src/shared/kotlin/B.kt", "class B")
        sample.write("src/main/resources/C.kt", "fun third(values: List<Int>) = $expression")
        sample.run("cpdCheck")
    }

    @Test
    fun `files the Kotlin source set leaves out are not compared`() {
        val script = """
            kotlin.sourceSets.main {
                kotlin.exclude("excluded/**")
                kotlin.exclude { it.path.startsWith("excludedInCode/") }
                kotlin.filter.exclude("filtered/**")
                kotlin.filter.exclude { it.path.startsWith("filteredInCode/") }
            }
        """
        val sample = SampleBuild(dir.root, "conventions.kotlin-jvm", script)
        sample.write("src/main/kotlin/A.kt", "fun first(values: List<Int>) = $expression")
        for (directory in listOf("excluded", "excludedInCode", "filtered", "filteredInCode")) {
            sample.write("src/main/kotlin/$directory/Copy.kt", "fun copy(values: List<Int>) = $expression")
        }
        sample.run("cpdCheck")
        sample.write("src/main/kotlin/compared/Copy.kt", "fun copy(values: List<Int>) = $expression")
        assertContains(sample.runAndFail("cpdCheck").output, "compared/Copy.kt:1")
    }

    @Test
    fun `only files the Kotlin source set includes are compared`() {
        val script = """kotlin.sourceSets.main { kotlin.include("kept/**") }"""
        val sample = SampleBuild(dir.root, "conventions.kotlin-jvm", script)
        sample.write("src/main/kotlin/kept/A.kt", "fun first(values: List<Int>) = $expression")
        sample.write("src/main/kotlin/B.kt", "fun second(values: List<Int>) = $expression")
        sample.run("cpdCheck")
        sample.write("src/main/kotlin/kept/C.kt", "fun third(values: List<Int>) = $expression")
        assertContains(sample.runAndFail("cpdCheck").output, "kept/C.kt:1")
    }

    @Test
    fun `generated and edited sources keep the configuration cache`() {
        val script = """
            val generate = tasks.register("generate") {
                val output = layout.buildDirectory.dir("generated/sample")
                outputs.dir(output)
                doLast { output.get().file("Generated.kt").asFile.writeText("class Generated") }
            }
            kotlin.sourceSets.main { kotlin.srcDir(generate) }
        """
        val sample = SampleBuild(dir.root, "conventions.kotlin-jvm", script)
        sample.write("src/main/kotlin/A.kt", "class A")
        sample.run("compileKotlin", "cpdCheck")
        assertContains(sample.run("compileKotlin", "cpdCheck").output, "Reusing configuration cache")
        sample.write("src/main/kotlin/A.kt", "class Edited")
        val edited = sample.run("compileKotlin", "cpdCheck")
        assertContains(edited.output, "Reusing configuration cache")
        assertEquals(TaskOutcome.SUCCESS, edited.task(":cpdReport")?.outcome, edited.output)
    }

    @Test
    fun `generated files are not compared when a source root contains the build directory`() {
        val script = """
            val generate = tasks.register("generate") {
                val output = layout.buildDirectory.dir("generated/sample")
                outputs.dir(output)
                doLast {
                    output.get().file("Copy.kt").asFile.writeText("fun copy(values: List<Int>) = $expression")
                }
            }
            kotlin.sourceSets.main {
                kotlin.setSrcDirs(listOf("."))
                kotlin.exclude("*.kts")
            }
            tasks.compileKotlin { dependsOn(generate) }
        """
        val sample = SampleBuild(dir.root, "conventions.kotlin-jvm", script)
        sample.write("A.kt", "fun first(values: List<Int>) = $expression")
        sample.run("compileKotlin", "cpdCheck")
        assertContains(sample.run("compileKotlin", "cpdCheck").output, "Reusing configuration cache")
        sample.write("B.kt", "fun second(values: List<Int>) = $expression")
        assertContains(sample.runAndFail("compileKotlin", "cpdCheck").output, "B.kt:1")
    }

    @Test
    fun `Android app checks Kotlin in both static roots including testing packages`() {
        val script = """android { namespace = "sample.app" }"""
        val sample = SampleBuild(dir.root, "conventions.android-app", script)
        sample.write("src/main/AndroidManifest.xml", "<manifest />")
        sample.write("src/main/kotlin/testing/A.kt", "package testing\nfun first(values: List<Int>) = $expression")
        sample.write("src/main/java/B.kt", "fun second(values: List<Int>) = $expression")
        val failure = sample.runAndFail("cpdCheck").output
        assertContains(failure, "src/main/kotlin/testing/A.kt:2")
        assertContains(failure, "src/main/java/B.kt:1")
    }

    @Test
    fun `main source sets are compared without imports tests fixtures or generated files`() {
        val script = """kotlin { android { namespace = "sample.library" } }"""
        val sample = SampleBuild(dir.root, "conventions.kmp-library", script)
        val imports = "import kotlin.collections.List\nimport kotlin.collections.Map\nimport kotlin.collections.Set"
        val source = "fun sizes(groups: List<Set<String>>) = groups.map { it.size }.sorted().sum()"
        sample.write("src/commonMain/kotlin/Common.kt", "$imports\n$source")
        val platform = "src/jvmMain/kotlin/Platform.kt"
        sample.write(platform, "$imports\nclass Platform")
        val excluded = listOf(
            "src/test/kotlin", "src/commonTest/kotlin", "src/testFixtures/kotlin", "src/main/generated",
            "build/generated", "src/commonMain/fixtures", "src/main/testing", "src/main/testFixtures",
        )
        for (path in excluded) {
            sample.write("$path/Copy.kt", source)
        }
        sample.run("cpdCheck")
        sample.write(platform, source)
        val failure = sample.runAndFail("cpdCheck").output
        assertContains(failure, "Common.kt:4")
        assertContains(failure, "Platform.kt:1")
    }
}
