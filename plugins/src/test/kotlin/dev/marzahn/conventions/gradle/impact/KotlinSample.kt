package dev.marzahn.conventions.gradle.impact

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import kotlin.test.assertEquals
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler

internal class KotlinSample(private val dir: File) {
    private val classDirectories = linkedMapOf<String, File>()
    private val libraries = mutableListOf<File>()
    private val sourceFiles = mutableListOf<File>()

    fun library(name: String, vararg sources: Pair<String, String>) {
        libraries += compile(name, sources.toMap())
    }

    fun module(path: String, vararg sources: Pair<String, String>) {
        classDirectories[path] = compile("$path/main", sources.toMap())
    }

    fun impactOfTests(path: String, vararg sources: Pair<String, String>): TestImpact {
        val testClasses = compile("$path/test", sources.toMap())
        return TestImpact.of(
            testClasses = ModuleClassFiles.read(path, listOf(testClasses)),
            mainClasses = classDirectories.map { (module, classes) -> ModuleClassFiles.read(module, listOf(classes)) },
            constantsBySourceFile = constantsNamedIn(sourceFiles.map(SourceFile::read)),
        )
    }

    private fun compile(name: String, sources: Map<String, String>): File {
        val root = dir.resolve(name.replace(':', '_'))
        val files = sources.map { (path, text) ->
            root.resolve("src/$path").apply {
                parentFile.mkdirs()
                writeText(text.trimIndent())
            }
        }
        sourceFiles += files
        val classes = root.resolve("classes").apply { mkdirs() }
        val classPath = (classDirectories.values + libraries).map { it.path } + System.getProperty("java.class.path")
        val messages = ByteArrayOutputStream()
        val exitCode = K2JVMCompiler().exec(
            PrintStream(messages),
            "-no-stdlib",
            "-no-reflect",
            "-jvm-target", "17",
            "-classpath", classPath.joinToString(File.pathSeparator),
            "-d", classes.path,
            *files.map { it.path }.toTypedArray(),
        )
        assertEquals(0, exitCode.code, messages.toString())
        return classes
    }
}
