package dev.marzahn.conventions.testing.selection

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds

private const val KEPT_RUNS = 50
private const val RUN_FILE_EXTENSION = "txt"
private const val UNFINISHED_FILE_EXTENSION = "tmp"

class TestRunHistory(private val directory: File) {
    fun add(run: TestRun) {
        directory.mkdirs()
        val unfinished = File.createTempFile("run", ".$UNFINISHED_FILE_EXTENSION", directory)
        try {
            unfinished.writeText(format(run))
            val finished = directory.resolve("${run.span.endMillis}-${UUID.randomUUID()}.$RUN_FILE_EXTENSION")
            Files.move(unfinished.toPath(), finished.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            unfinished.delete()
        }
        (filesFromLatest().drop(KEPT_RUNS) + filesOfKilledBuilds()).forEach { it.delete() }
    }

    fun latest(): List<TestRun> =
        filesFromLatest().take(KEPT_RUNS).mapNotNull { file -> runCatching { parse(file.readLines()) }.getOrNull() }

    private fun filesFromLatest(): List<File> = filesEndingIn(RUN_FILE_EXTENSION).sortedByDescending { it.name }

    private fun filesOfKilledBuilds(): List<File> {
        val noBuildWritesThisLong = System.currentTimeMillis() - 1.hours.inWholeMilliseconds
        return filesEndingIn(UNFINISHED_FILE_EXTENSION).filter { it.lastModified() < noBuildWritesThisLong }
    }

    private fun filesEndingIn(extension: String): List<File> =
        directory.listFiles { file -> file.extension == extension }.orEmpty().toList()

    companion object {
        fun directoryIn(gitDirectory: File, pathInRepository: String): File =
            gitDirectory.resolve("affected-check/test-runs").resolve(pathInRepository)
    }
}

private fun format(run: TestRun): String {
    val classes = run.slowestClasses.map { (testClass, time) ->
        listOf(testClass.module, testClass.name, time.inWholeMilliseconds)
    }
    return (listOf(listOf(run.span.startMillis, run.span.endMillis)) + classes)
        .joinToString("") { it.joinToString("\t", postfix = "\n") }
}

private fun parse(lines: List<String>): TestRun {
    val (startMillis, endMillis) = lines.first().split('\t').map(String::toLong)
    val slowestClasses = lines.drop(1).map { line ->
        val (module, name, millis) = line.split('\t')
        TestClassTime(ModuleTestClass(module, name), millis.toLong().milliseconds)
    }
    return TestRun(TimeSpan(startMillis, endMillis), slowestClasses)
}
