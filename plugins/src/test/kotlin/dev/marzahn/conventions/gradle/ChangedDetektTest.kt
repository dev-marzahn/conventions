package dev.marzahn.conventions.gradle

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.w3c.dom.Element

class ChangedDetektTest {
    @get:Rule
    val dir = TemporaryFolder()

    private data class ReportedFinding(val file: String, val rule: String, val line: String)

    @Test
    fun `a changed file gets the findings check gives it, in every kind of module`() {
        val sample = SampleBuild(dir.root, "conventions.affected-check", "")
        sample.write("config/detekt/detekt.yml", "style:\n  RedundantVisibilityModifier:\n    active: true")
        includeModel(sample)
        includeJvmModule(sample)
        includeKmpLibrary(sample)
        includeAndroidApp(sample)
        val unchangedSources = listOf(
            "jvm/src/main", "library/src/commonMain", "library/src/jvmMain", "library/src/androidMain", "app/src/main",
        )
        unchangedSources.forEach { sources -> writeUnchangedFile(sample, sources) }
        SampleRepository(dir.root).commitAsRemoteDefaultBranch()
        unchangedSources.forEach { sources -> writeChangedFile(sample, sources) }
        listOf("library/src/androidMain", "app/src/main").forEach { sources -> writeNewApiCall(sample, sources) }

        sample.runAndFail("check", "--continue")
        sample.runAndFail("affectedCheck", "--continue")

        val rulesByAnalysis = mapOf(
            "jvm" to "main" to setOf("UseOrEmpty"),
            "library" to "mainJvm" to setOf("UseOrEmpty"),
            "library" to "mainAndroid" to setOf("UseOrEmpty", "NewApi"),
            "app" to "debug" to setOf("UseOrEmpty", "NewApi"),
        )
        rulesByAnalysis.forEach { (analysis, rules) ->
            val (module, report) = analysis
            val ofChangedFiles = findings(module, report).filterNot { it.file.endsWith("Unchanged.kt") }
            assertEquals(ofChangedFiles, findings(module, "${report}Changed"), "$module $report")
            assertEquals(rules, ofChangedFiles.map { it.rule.substringAfterLast('.') }.toSet(), "$module $report")
        }
    }

    @Test
    fun `the module's own baseline and config apply`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.affected-check",
            """
            apply(plugin = "conventions.kotlin-jvm")

            tasks.withType<dev.detekt.gradle.Detekt>().configureEach {
                config.from(file("own.yml"))
                baseline = file("baseline-${'$'}name.xml")
            }
            """,
        )
        sample.write("own.yml", "empty-blocks:\n  EmptyFunctionBlock:\n    active: false")
        sample.write(
            "baseline-detektMain.xml",
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <SmellBaseline>
              <ManuallySuppressedIssues/>
              <CurrentIssues>
                <ID>UseOrEmpty:Sample.kt:text ?: &quot;&quot;</ID>
              </CurrentIssues>
            </SmellBaseline>
            """,
        )
        SampleRepository(dir.root).commitAsRemoteDefaultBranch()
        sample.write(
            "src/main/kotlin/sample/Sample.kt",
            """
            package sample

            fun nothing() {}

            fun recorded(text: String?): String = text ?: ""
            """,
        )

        val result = sample.run("detektMain", "detektChanged")

        assertEquals(TaskOutcome.SUCCESS, result.task(":detektMainChanged")?.outcome, result.output)
    }

    @Test
    fun `only a change to a Kotlin file runs an analysis`() {
        val sample = SampleBuild(dir.root, "conventions.affected-check", """apply(plugin = "conventions.kotlin-jvm")""")
        sample.writeKotlinClass("src/main/kotlin", "Sample")
        sample.write("src/main/java/sample/Legacy.java", "package sample; class Legacy {}")
        SampleRepository(dir.root).commitAsRemoteDefaultBranch()
        sample.write("notes.txt", "Not Kotlin")
        sample.write("src/main/java/sample/Legacy.java", "package sample; final class Legacy {}")

        val withoutKotlin = sample.run("detektChanged")

        assertEquals(TaskOutcome.NO_SOURCE, withoutKotlin.task(":detektMainChanged")?.outcome)

        sample.writeKotlinClass("src/main/kotlin", "Added")
        val edited = sample.run("detektChanged")

        assertContains(edited.output, "Reusing configuration cache")
        assertEquals(TaskOutcome.SUCCESS, edited.task(":detektMainChanged")?.outcome)
        assertEquals(TaskOutcome.UP_TO_DATE, sample.run("detektChanged").task(":detektMainChanged")?.outcome)
    }

    @Test
    fun `check and fastCheck analyse whole modules, and affectedCheck analyses only the changed files`() {
        val sample = SampleBuild(dir.root, "conventions.affected-check", "")
        includeKmpLibrary(sample)
        includeModel(sample)
        SampleRepository(dir.root).commitAsRemoteDefaultBranch()

        listOf("check", "fastCheck").forEach { task ->
            assertEquals(
                setOf("detektMainJvm", "detektTestJvm", "detektMainAndroid"),
                detektTasksOf(sample, ":library:$task"),
            )
        }
        assertEquals(
            setOf("detektChanged", "detektMainJvmChanged", "detektTestJvmChanged", "detektMainAndroidChanged"),
            detektTasksOf(sample, "affectedCheck"),
        )
    }

    private fun detektTasksOf(sample: SampleBuild, task: String): Set<String> =
        Regex(""":library:(detekt\w+) SKIPPED""").findAll(sample.run(task, "--dry-run").output)
            .map { it.groupValues[1] }
            .toSet()

    private fun findings(module: String, report: String): List<ReportedFinding> {
        val xml = File(dir.root, "$module/build/reports/detekt/$report.xml")
        val checkstyle = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml).documentElement
        return checkstyle.elements("file").flatMap { file ->
            file.elements("error").map { error ->
                ReportedFinding(file.getAttribute("name"), error.getAttribute("source"), error.getAttribute("line"))
            }
        }.sortedBy { "$it" }
    }

    private fun Element.elements(name: String): List<Element> =
        getElementsByTagName(name).let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element } }

    private fun includeModel(sample: SampleBuild) {
        sample.include("model")
        writeKmpBuildScript(sample, "model")
        sample.write(
            "model/src/commonMain/kotlin/model/Remote.kt",
            """
            package model

            public class Remote(public val text: String?)
            """,
        )
    }

    private fun includeJvmModule(sample: SampleBuild) {
        sample.include("jvm")
        sample.write(
            "jvm/build.gradle.kts",
            """
            plugins { id("conventions.kotlin-jvm") }

            kotlin { explicitApi() }

            dependencies { implementation(project(":model")) }
            """,
        )
    }

    private fun includeKmpLibrary(sample: SampleBuild) {
        sample.include("library")
        writeKmpBuildScript(
            sample,
            "library",
            """sourceSets.commonMain.dependencies { implementation(project(":model")) }""",
        )
    }

    private fun writeKmpBuildScript(sample: SampleBuild, module: String, dependencies: String = "") {
        sample.write(
            "$module/build.gradle.kts",
            """
            plugins { id("conventions.kmp-library") }

            kotlin {
                explicitApi()
                android { namespace = "sample.$module" }
                $dependencies
            }
            """,
        )
    }

    private fun includeAndroidApp(sample: SampleBuild) {
        sample.include("app")
        sample.write(
            "app/build.gradle.kts",
            """
            plugins { id("conventions.android-app") }

            android { namespace = "sample.app" }

            dependencies { implementation(project(":model")) }
            """,
        )
        sample.write("app/src/main/AndroidManifest.xml", "<manifest />")
    }

    private fun writeUnchangedFile(sample: SampleBuild, sources: String) {
        val packageName = packageOf(sources)
        sample.write(
            "$sources/kotlin/$packageName/Unchanged.kt",
            """
            package $packageName

            internal class Local(val text: String?)

            internal fun unchanged(text: String?): String = text ?: ""
            """,
        )
    }

    private fun writeChangedFile(sample: SampleBuild, sources: String) {
        val packageName = packageOf(sources)
        sample.write(
            "$sources/kotlin/$packageName/Edited.kt",
            """
            package $packageName

            import model.Remote

            internal fun textOfLocal(local: Local): String = local.text ?: ""

            internal fun textOfRemote(remote: Remote): String = remote.text ?: ""

            ${if (sources.startsWith("app/")) "" else "public fun loud(text: String): String = text.uppercase()"}
            """,
        )
    }

    private fun writeNewApiCall(sample: SampleBuild, sources: String) {
        val packageName = packageOf(sources)
        sample.write(
            "$sources/kotlin/$packageName/Recents.kt",
            """
            package $packageName

            import android.app.Activity

            internal fun hideFromRecents(activity: Activity) {
                activity.setRecentsScreenshotEnabled(false)
            }
            """,
        )
    }

    private fun packageOf(sources: String): String = sources.substringAfterLast('/').lowercase()
}
