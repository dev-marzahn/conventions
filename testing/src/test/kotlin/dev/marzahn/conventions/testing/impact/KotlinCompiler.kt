package dev.marzahn.conventions.testing.impact

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import kotlin.test.assertEquals
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler

fun compileKotlin(sources: List<File>, classPath: List<File>, classes: File) {
    val messages = ByteArrayOutputStream()
    val fullClassPath = classPath.map { it.path } + System.getProperty("java.class.path")
    val exitCode = K2JVMCompiler().exec(
        PrintStream(messages),
        "-no-stdlib",
        "-no-reflect",
        "-jvm-target", "17",
        "-classpath", fullClassPath.joinToString(File.pathSeparator),
        "-d", classes.path,
        *sources.map { it.path }.toTypedArray(),
    )
    assertEquals(0, exitCode.code, messages.toString())
}
