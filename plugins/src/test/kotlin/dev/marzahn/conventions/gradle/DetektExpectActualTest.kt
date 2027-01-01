package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertEquals
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

@Category(SampleBuilds::class)
class DetektExpectActualTest {
    @get:Rule val dir = TemporaryFolder()

    @Test
    fun `check passes on code that uses what only the actual or only the expect side declares`() {
        val result = kmpSample().run("check")

        listOf(":compileKotlinJvm", ":compileAndroidMain", ":detektMainJvm", ":detektMainAndroid").forEach { task ->
            assertEquals(TaskOutcome.SUCCESS, result.task(task)?.outcome, task)
        }
    }

    @Test
    fun `code that detekt can't resolve on either side fails check for each target`() {
        val sample = kmpSample(
            memberOfActualClass = "val noteSerializer = Note.serializer()",
            endOfActuals = "val lastSerializer = Note.serializer()",
            usage = "fun size(document: Document): Int = document.path.size + Note.serializer().hashCode()",
            defaultSerializer = "Note.serializer()",
        )
        sample.writeClassOnlyInActualObject()

        val result = sample.runAndFail("check", "--continue")

        val unresolved = Regex("""src/(\w+/kotlin/sample/\S+:\d+) detekt can't resolve this code: (.+)\.""")
            .findAll(result.output)
            .map { it.groupValues.drop(1).joinToString(" ") }
            .toSet()
        val positions = PLATFORMS.flatMap { platform ->
            listOf("Actuals.$platform.kt:7:31", "Actuals.$platform.kt:40:27", "Usage.kt:5:63", "Env.$platform.kt:10:39")
                .map { "${platform}Main/kotlin/sample/$it" }
        } + "commonMain/kotlin/sample/Expects.kt:30:64"
        val expected = positions.map { "$it UNRESOLVED_REFERENCE: Unresolved reference 'serializer'" }
        assertEquals(expected.toSet(), unresolved)
        listOf(":detektMainJvm", ":detektMainAndroid").forEach { task ->
            assertEquals(TaskOutcome.FAILED, result.task(task)?.outcome, task)
        }
    }

    private fun kmpSample(
        memberOfActualClass: String = "",
        endOfActuals: String = "",
        usage: String = "",
        defaultSerializer: String = "kotlinx.serialization.serializer<Note>()",
    ): SampleBuild {
        val sample = SampleBuild(
            dir.root,
            "conventions.kmp-library",
            """
            kotlin {
                compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }
                android { namespace = "sample.library" }
                sourceSets.commonMain.dependencies { implementation(conventions.kotlinx.serialization.json) }
            }

            tasks.named("cpdCheck") { enabled = false }
            """,
            catalogPlugins = listOf("kotlin.serialization"),
        )
        sample.writeSharedCode(defaultSerializer)
        PLATFORMS.forEach { platform ->
            sample.writeActuals(platform, memberOfActualClass, endOfActuals)
            sample.writeUsage(platform, usage)
        }
        return sample
    }

    private fun SampleBuild.writeSharedCode(defaultSerializer: String) {
        write(
            "src/commonMain/kotlin/sample/Expects.kt",
            """
            package sample

            expect class Document(name: String) {
                val name: String
                fun open(mode: String = "read"): String
            }

            expect class Lock()

            expect class Counter() {
                fun next(step: Int = 1): Int
            }

            expect enum class Theme { LIGHT, DARK }

            expect sealed class Event() {
                fun describe(): String
            }

            expect fun platformName(prefix: String = "on"): String

            expect val separator: String

            fun titleOf(document: Document): String = document.name + document.open() + platformName() + separator

            @kotlinx.serialization.Serializable
            class Note(val text: String)

            expect fun encode(
                serializer: kotlinx.serialization.KSerializer<Note> = $defaultSerializer,
            ): String

            expect class Folder() {
                fun find(name: String = "name"): Document
                fun find(name: String, index: Int): Document
            }

            expect annotation class Tag(val name: String = "tag")
            """,
        )
        write(
            "src/jvmSharedMain/kotlin/sample/Counter.kt",
            """
            package sample

            actual class Counter {
                val start: Int = 2

                actual fun next(step: Int): Int = start + step
            }

            fun startOf(counter: Counter): Int = counter.start + counter.next()
            """,
        )
    }

    private fun SampleBuild.writeActuals(platform: String, memberOfActualClass: String, endOfActuals: String) {
        write(
            "src/${platform}Main/kotlin/sample/Actuals.$platform.kt",
            """
            package sample

            actual class Document actual constructor(actual val name: String) : Comparable<Document> {
                constructor(name: String, folder: String) : this(folder + name)

                val path: List<String> = listOf(name)
                $memberOfActualClass

                actual fun open(mode: String): String = mode + name

                override fun compareTo(other: Document): Int = name.compareTo(other.name)
            }

            actual typealias Lock = java.util.concurrent.locks.ReentrantLock

            actual enum class Theme { LIGHT, DARK, SYSTEM }

            actual sealed class Event {
                actual fun describe(): String = "event"
            }

            class Opened(val at: Long) : Event()

            class Closed(val by: String) : Event()

            actual fun platformName(prefix: String): String = prefix + "$platform"

            actual val separator: String = "/"

            actual fun encode(serializer: kotlinx.serialization.KSerializer<Note>): String = serializer.toString()

            actual class Folder {
                actual fun find(name: String): Document = Document(name)

                actual fun find(name: String, index: Int): Document = Document(name + index)
            }

            actual annotation class Tag(actual val name: String)

            $endOfActuals
            """,
        )
    }

    private fun SampleBuild.writeUsage(platform: String, usage: String) {
        write(
            "src/${platform}Main/kotlin/sample/Usage.kt",
            """
            package sample

            import kotlin.concurrent.withLock

            $usage

            fun pathLength(document: Document): Int = document.path.sumOf { it.length }

            fun opened(document: Document): String = document.open().uppercase() + platformName() + separator

            fun openedIn(folder: String): String = Document("name", folder).open()

            fun pathIn(folder: Folder): List<String> = folder.find().path

            @Tag
            fun encoded(): String = encode()

            fun sorted(documents: List<Document>): List<Document> = documents.sorted()

            fun locked(lock: Lock): Int = lock.withLock { 1 }

            fun counted(): Int = Counter().start

            fun label(theme: Theme): String = when (theme) {
                Theme.LIGHT -> "light"
                Theme.DARK -> "dark"
                Theme.SYSTEM -> "system"
            }

            fun summary(event: Event): String = when (event) {
                is Opened -> event.at.toString()
                is Closed -> event.by
            }
            """,
        )
    }

    private fun SampleBuild.writeClassOnlyInActualObject() {
        write(
            "src/commonMain/kotlin/sample/Env.kt",
            """
            package sample

            expect object Env {
                val name: String
            }
            """,
        )
        PLATFORMS.forEach { platform ->
            write(
                "src/${platform}Main/kotlin/sample/Env.$platform.kt",
                """
                package sample

                actual object Env {
                    actual val name: String = "$platform"

                    @kotlinx.serialization.Serializable
                    class Extra(val text: String)
                }

                fun nameOfExtra(): String = Env.Extra.serializer().descriptor.serialName
                """,
            )
        }
    }

    private companion object {
        val PLATFORMS = listOf("jvm", "android")
    }
}
