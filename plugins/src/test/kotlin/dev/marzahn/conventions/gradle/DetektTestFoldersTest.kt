package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertEquals
import org.gradle.testkit.runner.BuildResult
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

@Category(SampleBuilds::class)
class DetektTestFoldersTest {
    @get:Rule
    val dir = TemporaryFolder()

    private class SourceFolder(val module: String, val sourceSet: String, val path: String, val holdsTests: Boolean)

    @Test
    fun `tests are told from app code in folders of any name, in whole modules and in changed files`() {
        val folders = listOf(
            SourceFolder("clientTest", "main", "src", holdsTests = false),
            SourceFolder("clientTest", "test", "test", holdsTests = true),
            SourceFolder("library", "commonMain", "src", holdsTests = false),
            SourceFolder("library", "jvmMain", "src@jvm", holdsTests = false),
            SourceFolder("library", "androidMain", "src@android", holdsTests = false),
            SourceFolder("library", "commonTest", "test", holdsTests = true),
            SourceFolder("library", "jvmTest", "test@jvm", holdsTests = true),
            SourceFolder("library", "androidHostTest", "test@android", holdsTests = true),
            SourceFolder("library", "androidDeviceTest", "deviceTest/src", holdsTests = true),
            SourceFolder("app", "main", "src", holdsTests = false),
            SourceFolder("app", "debug", "src@debug", holdsTests = false),
            SourceFolder("app", "test", "test", holdsTests = true),
            SourceFolder("app", "androidTest", "deviceTest/src", holdsTests = true),
        )
        val sample = sampleWith(folders, setsFolders = true)

        assertTestsAreToldApart(sample, folders)
    }

    @Test
    fun `tests are told from app code in the default folders`() {
        val folders = listOf(
            SourceFolder("clientTest", "main", "src/main/kotlin", holdsTests = false),
            SourceFolder("clientTest", "test", "src/test/kotlin", holdsTests = true),
            SourceFolder("library", "commonMain", "src/commonMain/kotlin", holdsTests = false),
            SourceFolder("library", "jvmMain", "src/jvmMain/kotlin", holdsTests = false),
            SourceFolder("library", "androidMain", "src/androidMain/kotlin", holdsTests = false),
            SourceFolder("library", "commonTest", "src/commonTest/kotlin", holdsTests = true),
            SourceFolder("library", "jvmTest", "src/jvmTest/kotlin", holdsTests = true),
            SourceFolder("library", "androidHostTest", "src/androidHostTest/kotlin", holdsTests = true),
            SourceFolder("library", "androidDeviceTest", "src/androidDeviceTest/kotlin", holdsTests = true),
            SourceFolder("app", "main", "src/main/kotlin", holdsTests = false),
            SourceFolder("app", "debug", "src/debug/kotlin", holdsTests = false),
            SourceFolder("app", "test", "src/test/java", holdsTests = true),
            SourceFolder("app", "androidTest", "src/androidTest/kotlin", holdsTests = true),
        )
        val sample = sampleWith(folders, setsFolders = false)

        assertTestsAreToldApart(sample, folders)
    }

    @Test
    fun `folders that main code shares with tests keep the meaning of their name`() {
        val folders = listOf(
            SourceFolder("clientTest", "main", "src/shared/kotlin", holdsTests = false),
            SourceFolder("clientTest", "main", "src/sharedTest/kotlin", holdsTests = true),
            SourceFolder("server", "main", "src", holdsTests = false),
            SourceFolder("server", "main", "src/sharedTest/kotlin", holdsTests = true),
        )
        val sample = SampleBuild(dir.root, "conventions.affected-check", "")
        includeModel(sample)
        folders.groupBy { it.module }.forEach { (module, shared) ->
            val paths = shared.joinToString { "\"${it.path}\"" }
            includeJvm(
                sample,
                module,
                """listOf("main", "test").forEach { name -> sourceSets.named(name) { kotlin.srcDirs($paths) } }""",
            )
        }
        folders.forEach { writeProbe(sample, it.module, it.path, "probe") }

        val result = sample.runAndFail(":clientTest:detektMain", ":server:detektMain", "--continue")

        assertEquals(folders.associate { "${it.module}/${it.path}/probe" to rulesFor(it) }, rulesByDirectory(result))
    }

    @Test
    fun `what an app sets in its own config wins over the folders from Gradle`() {
        val sample = SampleBuild(dir.root, "conventions.affected-check", "")
        includeModel(sample)
        val folders = listOf(
            SourceFolder("clientTest", "main", "src", holdsTests = false),
            SourceFolder("clientTest", "test", "test", holdsTests = true),
        )
        includeJvm(sample, "clientTest", settingFolders(folders))
        sample.write(
            "config/detekt/detekt.yml",
            """
            style:
              ForbiddenMethodCall:
                excludes: ['**/src/**']
            conventions:
              mainSourceRoots: ['clientTest/test']
              testSourceRoots: ['clientTest/src']
            """,
        )
        folders.forEach { writeProbe(sample, it.module, it.path, "probe") }

        val result = sample.runAndFail(":clientTest:detektMain", ":clientTest:detektTest", "--continue")

        assertEquals(
            mapOf("clientTest/src/probe" to TEST_RULES, "clientTest/test/probe" to APP_RULES),
            rulesByDirectory(result),
        )
    }

    private fun sampleWith(folders: List<SourceFolder>, setsFolders: Boolean): SampleBuild {
        val sample = SampleBuild(dir.root, "conventions.affected-check", "")
        includeModel(sample)
        val settings = folders.groupBy { it.module }.mapValues { (_, ofModule) ->
            if (setsFolders) settingFolders(ofModule) else ""
        }
        includeJvm(sample, "clientTest", settings.getValue("clientTest"))
        includeLibrary(sample, settings.getValue("library"))
        includeApp(sample, settings.getValue("app"))
        return sample
    }

    private fun settingFolders(folders: List<SourceFolder>): String =
        folders.joinToString("\n") { folder ->
            """sourceSets.named("${folder.sourceSet}") { kotlin.setSrcDirs(listOf("${folder.path}")) }"""
        }

    private fun assertTestsAreToldApart(sample: SampleBuild, folders: List<SourceFolder>) {
        SampleRepository(dir.root).commitAsRemoteDefaultBranch()
        val expected = mutableMapOf<String, List<String>>()
        folders.forEach { folder ->
            val packages = if (folder.holdsTests) listOf("probe") else listOf("probe", "test")
            packages.forEach { packageName ->
                writeProbe(sample, folder.module, folder.path, packageName)
                expected["${folder.module}/${folder.path}/$packageName"] = rulesFor(folder)
            }
        }
        val deviceTests = folders.filter { it.sourceSet in DEVICE_TESTS }
            .map { "${it.module}/${it.path}/probe" }
            .toSet()

        assertEquals(expected, rulesByDirectory(sample.runAndFail(*WHOLE_MODULE_TASKS, "--continue")))
        assertEquals(expected - deviceTests, rulesByDirectory(sample.runAndFail("detektChanged", "--continue")))
    }

    private fun rulesFor(folder: SourceFolder): List<String> = if (folder.holdsTests) TEST_RULES else APP_RULES

    private fun rulesByDirectory(result: BuildResult): Map<String, List<String>> =
        PROBE_FINDING.findAll(result.output)
            .map { it.destructured }
            .distinctBy { (directory, position, rule) -> Triple(directory, position, rule) }
            .filter { (_, _, rule) -> rule in TEST_RULES + APP_RULES }
            .groupBy({ (directory) -> directory.substringAfter("${dir.root.name}/") }, { (_, _, rule) -> rule })
            .mapValues { (_, rules) -> rules.sorted() }

    private fun includeModel(sample: SampleBuild) {
        sample.include("model")
        sample.write(
            "model/build.gradle.kts",
            """
            plugins { id("conventions.kmp-library") }

            kotlin { android { namespace = "sample.model" } }
            """,
        )
        val sources = "model/src/commonMain/kotlin"
        sample.write(
            "$sources/model/Model.kt",
            """
            package model

            const val GUTTER_PX = 8

            fun normalise() = Unit
            """,
        )
        sample.write(
            "$sources/io/ktor/Ktor.kt",
            """
            package io.ktor.client.statement

            class HttpResponse

            fun HttpResponse.bodyAsText(): String = toString()
            """,
        )
        sample.write(
            "$sources/kotlinx/Coroutines.kt",
            "package kotlinx.coroutines\n\nfun <T> runBlocking(block: () -> T): T = block()",
        )
        sample.write(
            "$sources/androidx/Room.kt",
            """
            package androidx.room.migration

            abstract class Migration {
                abstract fun migrate()
            }
            """,
        )
    }

    private fun includeJvm(sample: SampleBuild, module: String, folders: String) {
        sample.include(module)
        sample.write(
            "$module/build.gradle.kts",
            """
            plugins { id("conventions.kotlin-jvm") }

            kotlin { $folders }

            dependencies {
                implementation(project(":model"))
                implementation(kotlin("test"))
            }
            """,
        )
    }

    private fun includeLibrary(sample: SampleBuild, folders: String) {
        sample.include("library")
        sample.write(
            "library/build.gradle.kts",
            """
            plugins { id("conventions.kmp-library") }

            kotlin {
                android {
                    namespace = "sample.library"
                    withHostTest {}
                    withDeviceTest {}
                }
                sourceSets.commonMain.dependencies {
                    implementation(project(":model"))
                    implementation(kotlin("test"))
                }
                $folders
            }
            """,
        )
    }

    private fun includeApp(sample: SampleBuild, folders: String) {
        sample.include("app")
        sample.write(
            "app/build.gradle.kts",
            """
            plugins { id("conventions.android-app") }

            android {
                namespace = "sample.app"
                $folders
            }

            dependencies {
                implementation(project(":model"))
                implementation(kotlin("test"))
            }
            """,
        )
        sample.write("app/src/main/AndroidManifest.xml", "<manifest />")
    }

    private fun writeProbe(sample: SampleBuild, module: String, sources: String, packageName: String) {
        val kotlinPackage = "$packageName.${sources.filter(Char::isLetter).lowercase()}"
        sample.write(
            "$module/$sources/$packageName/Probe.kt",
            """
            package $kotlinPackage

            import androidx.room.migration.Migration
            import io.ktor.client.statement.HttpResponse
            import io.ktor.client.statement.bodyAsText
            import kotlin.test.assertEquals
            import kotlin.time.Duration.Companion.seconds
            import kotlin.time.TimeSource
            import kotlin.time.measureTime
            import kotlinx.coroutines.runBlocking
            import model.GUTTER_PX
            import model.normalise

            class AddTags : Migration() {
                override fun migrate() = normalise()
            }

            fun body(response: HttpResponse): String = response.bodyAsText()

            fun blocks() = runBlocking { normalise() }

            fun restates(width: Int) = assertEquals(GUTTER_PX, width)

            const val EXPECTED_PX = 8

            fun comparesWithOwnConstant(width: Int) = assertEquals(EXPECTED_PX, width)

            fun measures() = check(measureTime { normalise() } < 5.seconds)

            fun polls() {
                val deadline = TimeSource.Monotonic.markNow() + 5.seconds
                while (!deadline.hasPassedNow()) normalise()
            }
            """,
        )
    }

    private companion object {
        val TEST_RULES = listOf("MeasuredTimeAssertion", "RealTimeWait", "RestatedDesignValue")
        val APP_RULES = listOf("ForbiddenMethodCall", "MigrationCallsLiveCode", "RunBlockingOutsideMain")
        val DEVICE_TESTS = setOf("androidDeviceTest", "androidTest")
        val WHOLE_MODULE_TASKS = arrayOf(
            ":clientTest:detektMain",
            ":clientTest:detektTest",
            ":library:detektMainJvm",
            ":library:detektTestJvm",
            ":library:detektMainAndroid",
            ":library:detektHostTestAndroid",
            ":library:detektDeviceTestAndroid",
            ":app:detektDebug",
            ":app:detektDebugUnitTest",
            ":app:detektDebugAndroidTest",
        )
        val PROBE_FINDING = Regex("""(\S+)/Probe\.kt:(\d+:\d+).*\[(\w+)]""")
    }
}
