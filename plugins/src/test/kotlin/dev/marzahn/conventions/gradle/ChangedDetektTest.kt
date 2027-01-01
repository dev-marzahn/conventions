package dev.marzahn.conventions.gradle

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder
import org.w3c.dom.Element

@Category(SampleBuilds::class)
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
            assertEquals(ofChangedFiles, findingsInChangedFiles(module, report), "$module $report")
            assertEquals(rules, ofChangedFiles.map { it.rule.substringAfterLast('.') }.toSet(), "$module $report")
        }
    }

    @Test
    fun `a guard or a test's constant in an unchanged file brings no finding that check doesn't have`() {
        val sample = SampleBuild(dir.root, "conventions.affected-check", "")
        includeModel(sample)
        includeJvmModule(sample, """dependencies { testImplementation(kotlin("test")) }""")
        includeKmpLibrary(sample, """sourceSets.commonTest.dependencies { implementation(kotlin("test")) }""")
        includeAndroidApp(sample, """dependencies { testImplementation(kotlin("test")) }""")
        val androidSources = listOf("library/src/androidMain", "app/src/main")
        val sourcesByTests = mapOf(
            "jvm/src/test" to "jvm/src/main",
            "library/src/commonTest" to "library/src/commonMain",
            "app/src/test" to "app/src/main",
        )
        androidSources.forEach { sources -> writeVersionGuard(sample, sources) }
        sourcesByTests.forEach { (tests, sources) -> writeConstants(sample, tests, sources) }
        SampleRepository(dir.root).commitAsRemoteDefaultBranch()
        androidSources.forEach { sources ->
            writeNewApiCall(sample, sources)
            writeGuardedNewApiCall(sample, sources)
        }
        sourcesByTests.keys.forEach { tests -> writeAssertions(sample, tests) }

        sample.runAndFail("check", "--continue")
        sample.runAndFail("affectedCheck", "--continue")

        val findingsByAnalysis = mapOf(
            "library" to "mainAndroid" to listOf("Recents.kt" to "NewApi"),
            "app" to "debug" to listOf("Recents.kt" to "NewApi"),
            "jvm" to "test" to listOf("LayoutTest.kt" to "RestatedDesignValue"),
            "library" to "testJvm" to listOf("LayoutTest.kt" to "RestatedDesignValue"),
            "app" to "debugUnitTest" to listOf("LayoutTest.kt" to "RestatedDesignValue"),
        )
        findingsByAnalysis.forEach { (analysis, expected) ->
            val (module, report) = analysis
            val ofCheck = findings(module, report)
            assertEquals(ofCheck, findingsInChangedFiles(module, report), "$module $report")
            assertEquals(
                expected,
                ofCheck.map { it.file.substringAfterLast('/') to it.rule.substringAfterLast('.') },
                "$module $report",
            )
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
    fun `a changed subclass of an unchanged sealed interface passes, even where the module turns UnresolvedCode on`() {
        val sample = SampleBuild(dir.root, "conventions.affected-check", "")
        val detektTasksByModule = mapOf("shared" to listOf("detektMain"), "strict" to listOf("detektMain", "detektOwn"))
        sample.include(*detektTasksByModule.keys.toTypedArray())
        sample.write("shared/build.gradle.kts", """plugins { id("conventions.kotlin-jvm") }""")
        sample.write(
            "strict/build.gradle.kts",
            """
            plugins { id("conventions.kotlin-jvm") }

            detekt { config.from(file("own.yml")) }

            tasks.register<dev.detekt.gradle.Detekt>("detektOwn") {
                setSource(file("src/main/kotlin"))
                libraries.from(tasks.named<dev.detekt.gradle.Detekt>("detektMain").map { it.libraries })
            }
            """,
        )
        sample.write("strict/own.yml", "conventions:\n  UnresolvedCode:\n    active: true")
        detektTasksByModule.keys.forEach { module ->
            sample.write("$module/src/main/kotlin/sample/Shape.kt", "package sample\n\nsealed interface Shape")
        }
        SampleRepository(dir.root).commitAsRemoteDefaultBranch()
        detektTasksByModule.keys.forEach { module ->
            sample.write("$module/src/main/kotlin/sample/Circle.kt", "package sample\n\nclass Circle : Shape")
        }

        val result = sample.run("affectedCheck")

        detektTasksByModule.forEach { (module, detektTasks) ->
            detektTasks.forEach { task ->
                assertEquals(TaskOutcome.SUCCESS, result.task(":$module:${task}Changed")?.outcome, "$module $task")
            }
        }
    }

    @Test
    fun `a whole module is analysed on one thread unless the app asks for more`() {
        val sample = buildPrintingDetektArguments()
        sample.writeKotlinClass("src/main/kotlin", "Sample")

        val wholeModule = sample.run("detektMain")

        assertEquals(TaskOutcome.SUCCESS, wholeModule.task(":detektMain")?.outcome)
        assertFalse(PARALLEL_ARGUMENT in wholeModule.output, wholeModule.output)
    }

    @Test
    fun `an app's parallel analysis applies to whole modules, never to the changed files`() {
        val sample = buildPrintingDetektArguments("parallel = true")
        SampleRepository(dir.root).commitAsRemoteDefaultBranch()
        sample.writeKotlinClass("src/main/kotlin", "Added")

        assertContains(sample.run("detektMain").output, PARALLEL_ARGUMENT)

        val changedOnly = sample.run("detektChanged")

        assertEquals(TaskOutcome.SUCCESS, changedOnly.task(":detektMainChanged")?.outcome)
        assertFalse(PARALLEL_ARGUMENT in changedOnly.output, changedOnly.output)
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
    fun `a reverted change takes its reports but never their folder, even if the app moves detekt's reports`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.affected-check",
            """
            allprojects {
                tasks.withType<dev.detekt.gradle.Detekt>().configureEach {
                    reports.html.outputLocation = project.layout.buildDirectory.file("own/report.html")
                }
            }
            """,
        )
        includeModel(sample)
        includeKmpLibrary(sample)
        writeUnchangedFile(sample, "library/src/commonMain")
        val repository = SampleRepository(dir.root)
        repository.commitAsRemoteDefaultBranch()
        writeChangedFile(sample, "library/src/commonMain")
        sample.runAndFail("detektChanged", "--continue")
        val analyses = setOf("detektMainJvmChanged", "detektMainAndroidChanged")
        val reports = File(dir.root, "library/build").walk()
            .filter { it.isFile && (it.nameWithoutExtension in analyses || it.name == "report.html") }
            .toList()
        assertEquals(analyses, reports.filter { it.extension == "html" }.map { it.nameWithoutExtension }.toSet())

        repository.delete("library/src/commonMain/kotlin/commonmain/Edited.kt")
        sample.run("detektChanged")

        assertEquals(emptyList(), reports.filter(File::exists))
        assertEquals(emptyList(), reports.map(File::getParentFile).distinct().filterNot(File::exists))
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

    private fun buildPrintingDetektArguments(detektSetting: String = ""): SampleBuild =
        SampleBuild(
            dir.root,
            "conventions.affected-check",
            """
            apply(plugin = "conventions.kotlin-jvm")

            tasks.withType<dev.detekt.gradle.Detekt>().configureEach {
                debug = true
                $detektSetting
            }
            """,
        )

    private fun detektTasksOf(sample: SampleBuild, task: String): Set<String> =
        Regex(""":library:(detekt\w+) SKIPPED""").findAll(sample.run(task, "--dry-run").output)
            .map { it.groupValues[1] }
            .toSet()

    private fun findings(module: String, report: String): List<ReportedFinding> =
        findingsIn(File(dir.root, "$module/build/reports/detekt/$report.xml"))

    private fun findingsInChangedFiles(module: String, report: String): List<ReportedFinding> =
        findingsIn(File(dir.root, "$module/build/conventions/detekt/detekt${report.capitalized()}Changed.xml"))

    private fun findingsIn(xml: File): List<ReportedFinding> {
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

    private fun includeJvmModule(sample: SampleBuild, testDependencies: String = "") {
        sample.include("jvm")
        sample.write(
            "jvm/build.gradle.kts",
            """
            plugins { id("conventions.kotlin-jvm") }

            kotlin { explicitApi() }

            dependencies { implementation(project(":model")) }

            $testDependencies
            """,
        )
    }

    private fun includeKmpLibrary(sample: SampleBuild, testDependencies: String = "") {
        sample.include("library")
        writeKmpBuildScript(
            sample,
            "library",
            """
                sourceSets.commonMain.dependencies { implementation(project(":model")) }
                $testDependencies
            """,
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

    private fun includeAndroidApp(sample: SampleBuild, testDependencies: String = "") {
        sample.include("app")
        sample.write(
            "app/build.gradle.kts",
            """
            plugins { id("conventions.android-app") }

            android { namespace = "sample.app" }

            dependencies { implementation(project(":model")) }

            $testDependencies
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

    private fun writeVersionGuard(sample: SampleBuild, sources: String) {
        val packageName = packageOf(sources)
        sample.write(
            "$sources/kotlin/$packageName/Guard.kt",
            """
            package $packageName

            import android.os.Build

            internal val hidesFromRecents: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            """,
        )
    }

    private fun writeGuardedNewApiCall(sample: SampleBuild, sources: String) {
        val packageName = packageOf(sources)
        sample.write(
            "$sources/kotlin/$packageName/GuardedRecents.kt",
            """
            package $packageName

            import android.app.Activity

            internal fun hideFromRecentsIfPossible(activity: Activity) {
                if (hidesFromRecents) activity.setRecentsScreenshotEnabled(false)
            }
            """,
        )
    }

    private fun writeConstants(sample: SampleBuild, tests: String, sources: String) {
        sample.write("$sources/kotlin/layout/Gutter.kt", "package layout\n\ninternal const val GUTTER_PX = 8")
        sample.write("$tests/kotlin/layout/Expected.kt", "package layout\n\ninternal const val EXPECTED_PX = 8")
    }

    private fun writeAssertions(sample: SampleBuild, tests: String) {
        sample.write(
            "$tests/kotlin/layout/LayoutTest.kt",
            """
            package layout

            import kotlin.test.assertEquals

            internal fun assertLayout(width: Int) {
                assertEquals(EXPECTED_PX, width)
                assertEquals(GUTTER_PX, width)
            }
            """,
        )
    }

    private fun packageOf(sources: String): String = sources.substringAfterLast('/').lowercase()

    private companion object {
        const val PARALLEL_ARGUMENT = "--parallel"
    }
}
