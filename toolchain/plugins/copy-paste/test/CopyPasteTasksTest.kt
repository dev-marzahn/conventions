package dev.marzahn.conventions.toolchain.copypaste

import dev.marzahn.conventions.duplicates.findDuplicates
import kotlin.io.path.createDirectories
import kotlin.io.path.createParentDirectories
import kotlin.io.path.createTempDirectory
import kotlin.io.path.div
import kotlin.io.path.moveTo
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.jetbrains.amper.plugins.CompilationSources
import org.jetbrains.amper.plugins.CompilationType
import org.jetbrains.amper.plugins.Dependency
import org.jetbrains.amper.plugins.Platform
import org.jetbrains.amper.plugins.PlatformSources

class CopyPasteTasksTest {
    private val module = createTempDirectory()
    private val report = module / "build/duplicates.txt"
    private val baseline = module / "config/cpd/baseline.txt"

    @AfterTest
    fun deleteModule() {
        module.toFile().deleteRecursively()
    }

    private fun write(path: String, text: String) = (module / path).createParentDirectories().writeText(text)

    private fun total(name: String) = "fun $name(values: List<Int>) = values.filter { it > 0 }.map { it * it }.sum()\n"

    private fun sources(vararg foldersByPlatform: Pair<Platform, List<String>>) = object : PlatformSources {
        override val from: Dependency.Local get() = error("The tasks read only the folders")
        override val sources = foldersByPlatform.map { (platform, folders) ->
            object : CompilationSources {
                override val platform = platform
                override val compilation = CompilationType.Main
                override val sourceDirectories = folders.map { module / it }
            }
        }
    }

    private val multiplatform = sources(
        Platform.Jvm to listOf("src", "src@jvm"),
        Platform.Android to listOf("src", "src@android"),
    )
    private val androidApp = sources(Platform.Android to listOf("src", "src@debug", "src@release"))

    private fun check(sources: PlatformSources) {
        reportDuplicates(module.toString(), sources, report)
        checkDuplicates("library", module.toString(), sources, report, baseline)
    }

    private fun writeBaselineAsGradleDoes() {
        val files = module.toFile().walk().filter { it.extension == "kt" }.sorted().toList()
        findDuplicates(files, module.toFile()).writeBaselineTo(baseline.createParentDirectories().toFile())
    }

    private fun move(gradleFolder: String, forkFolder: String) {
        val moving = createTempDirectory(module) / "moving"
        (module / gradleFolder).moveTo(moving)
        moving.toFile().copyRecursively((module / forkFolder).createDirectories().toFile())
    }

    @Test
    fun `a block repeated in shared and platform code fails with the place of each copy`() {
        write("src/Shared.kt", total("shared"))
        write("src@jvm/Platform.kt", "\n" + total("platform"))

        val failure = assertFailsWith<IllegalStateException> { check(multiplatform) }

        assertContains(failure.message.orEmpty(), "src/Shared.kt:1, src@jvm/Platform.kt:2")
    }

    private val repeated = "(values: List<Int>) {\n    val total = values.filter { it > 0 }.sum()\n"

    private fun writeCopiesGroupedByReadingOrder(sharedFolder: String, platformFolder: String) {
        write("$sharedFolder/app/Longer.kt", "fun longer$repeated    val rest = 1\n}\n")
        write("$sharedFolder/app/Shorter.kt", "fun shorter$repeated    var rest = 2\n}\n")
        write("$platformFolder/app/Platform.kt", "fun platform$repeated    val other = 3\n}\n")
    }

    private fun assertAcceptsOnlyTheBaseline(sources: PlatformSources, platform: String) {
        check(sources)

        write("src@$platform/app/Copy.kt", total("first") + total("second"))
        val failure = assertFailsWith<IllegalStateException> { check(sources) }

        val newCopies = failure.message.orEmpty().lines().drop(1)
        assertEquals(listOf("28 tokens: src@$platform/app/Copy.kt:1, src@$platform/app/Copy.kt:2"), newCopies)
    }

    private fun assertBaselineOutlivesMove(sources: PlatformSources, platform: String) {
        writeCopiesGroupedByReadingOrder("src/commonMain/kotlin", "src/${platform}Main/kotlin")
        writeBaselineAsGradleDoes()
        move("src/${platform}Main/kotlin", "src@$platform")
        move("src/commonMain/kotlin", "src")

        assertAcceptsOnlyTheBaseline(sources, platform)
    }

    @Test
    fun `a baseline that Gradle wrote after the sources moved is accepted`() {
        writeCopiesGroupedByReadingOrder("src", "src@android")
        writeBaselineAsGradleDoes()

        assertAcceptsOnlyTheBaseline(multiplatform, platform = "android")
    }

    @Test
    fun `a multiplatform module keeps the baseline from before its sources moved`() =
        assertBaselineOutlivesMove(multiplatform, platform = "android")

    @Test
    fun `a multiplatform module with one platform keeps the baseline from before its sources moved`() =
        assertBaselineOutlivesMove(sources(Platform.Jvm to listOf("src", "src@jvm")), platform = "jvm")

    @Test
    fun `lines of the baseline that are no entries accept nothing and break nothing`() {
        write("src/Shared.kt", total("shared"))
        write("src@jvm/Platform.kt", total("platform"))
        write("config/cpd/baseline.txt", "\n<<<<<<< HEAD\n=======\n")

        val failure = assertFailsWith<IllegalStateException> { check(multiplatform) }

        assertContains(failure.message.orEmpty(), "CPD found 1 new Kotlin duplicates")
    }

    @Test
    fun `an Android app keeps the baseline from before its sources moved`() {
        write("src/main/java/app/Main.kt", total("main"))
        write("src/release/kotlin/app/Release.kt", total("release"))
        writeBaselineAsGradleDoes()
        move("src/release/kotlin", "src@release")
        move("src/main/java", "src")

        check(androidApp)

        write("src@debug/app/Debug.kt", total("debug"))
        val failure = assertFailsWith<IllegalStateException> { check(androidApp) }

        assertContains(failure.message.orEmpty(), "src@debug/app/Debug.kt:1")
    }

    @Test
    fun `a baseline written here names the module's own folders and accepts only what is there`() {
        write("src/Shared.kt", total("shared"))
        write("src@android/Platform.kt", total("platform"))
        reportDuplicates(module.toString(), multiplatform, report)
        writeBaseline(report, baseline)

        assertContains(baseline.readText(), "src/Shared.kt, src@android/Platform.kt")
        check(multiplatform)

        write("src/Shared.kt", total("shared") + total("again"))
        assertFailsWith<IllegalStateException> { check(multiplatform) }
    }
}
