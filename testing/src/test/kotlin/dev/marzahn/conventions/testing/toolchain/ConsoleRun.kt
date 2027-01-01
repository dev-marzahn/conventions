package dev.marzahn.conventions.testing.toolchain

import java.io.File
import java.nio.file.Files
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

private fun filesIn(property: String): List<File> =
    System.getProperty(property).split(File.pathSeparator).map(::File)

class ConsoleRun(
    val exitCode: Int,
    val output: String,
    val messageByFailedTest: Map<String, String>,
    val passed: Set<String>,
) {
    val testsRun: Set<String> get() = passed + messageByFailedTest.keys
}

fun runWithoutGradle(
    classPath: List<File>,
    console: List<String>,
    environment: Map<String, String> = emptyMap(),
    jvmArguments: List<String> = emptyList(),
    moduleDirectory: File = File("").absoluteFile,
): ConsoleRun {
    val reports = Files.createTempDirectory("junit-reports").toFile()
    val output = File.createTempFile("console", ".txt")
    try {
        val java = File(System.getProperty("java.home"), "bin/java").path
        val fullClassPath = filesIn("test.junitConsole") + filesIn("test.testingClassPath") + classPath
        val process = ProcessBuilder(
            listOf(java, "-cp", fullClassPath.joinToString(File.pathSeparator)) + jvmArguments +
                listOf("org.junit.platform.console.ConsoleLauncher", "execute", "--reports-dir=$reports") + console,
        ).directory(moduleDirectory).redirectErrorStream(true).redirectOutput(output).apply {
            environment().keys.removeAll { it == "CI" || it.startsWith("CONVENTIONS_") }
            environment().putAll(environment)
        }.start()
        val exitCode = process.waitFor()
        val testCases = reports.listFiles().orEmpty().flatMap(::testCasesIn)
        return ConsoleRun(
            exitCode = exitCode,
            output = output.readText(),
            messageByFailedTest = testCases.mapNotNull { test -> failureOf(test)?.let { nameOf(test) to it } }.toMap(),
            passed = testCases.filter { failureOf(it) == null }.mapTo(mutableSetOf(), ::nameOf),
        )
    } finally {
        reports.deleteRecursively()
        output.delete()
    }
}

private fun testCasesIn(report: File): List<Element> {
    val testCases = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(report)
        .getElementsByTagName("testcase")
    return (0 until testCases.length).map { testCases.item(it) as Element }
}

private fun nameOf(test: Element): String =
    test.getAttribute("classname").substringAfterLast('.') + "." + test.getAttribute("name").removeSuffix("()")

private fun failureOf(test: Element): String? =
    listOf("failure", "error").firstNotNullOfOrNull { test.getElementsByTagName(it).item(0) as Element? }
        ?.getAttribute("message")
