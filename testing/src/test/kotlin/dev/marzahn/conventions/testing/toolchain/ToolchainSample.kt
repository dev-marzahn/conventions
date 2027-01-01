package dev.marzahn.conventions.testing.toolchain

import dev.marzahn.conventions.testing.impact.compileKotlin
import dev.marzahn.conventions.testing.selection.ChangeStatus
import dev.marzahn.conventions.testing.selection.ChangedFile
import dev.marzahn.conventions.testing.selection.ChangedFiles
import java.io.File
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

class ToolchainSample(val root: File, private val dependenciesByModule: Map<String, List<String>>) {
    private val artifacts = root.resolve("build/artifacts/CompiledJvmArtifact")

    fun write(path: String, text: String = "") {
        root.resolve(path).apply { parentFile.mkdirs() }.writeText(text.trimIndent())
    }

    fun build() {
        dependenciesByModule.forEach { (module, dependencies) ->
            write("$module/module.yaml", "product: jvm/lib\n")
            val mainClassPath = dependencies.map(::jarOf)
            val mainClasses = compile(module, "src", "${module}jvm", mainClassPath)
            pack(mainClasses, jarOf(module))
            compile(module, "test", "${module}jvmTest", mainClassPath + mainClasses)
        }
    }

    fun runTests(module: String, environment: Map<String, String> = emptyMap()): ConsoleRun {
        val tests = artifacts.resolve("${module}jvmTest/kotlin-output")
        val jars = (listOf(module) + dependenciesByModule.getValue(module)).map(::jarOf)
        return runTests(module, tests, jars, environment)
    }

    fun runAndroidTests(module: String, environment: Map<String, String>): ConsoleRun {
        val tests = artifacts.resolve("${module}androidTestdebug/kotlin-output")
        artifacts.resolve("${module}jvmTest/kotlin-output").copyRecursively(tests)
        val jars = (listOf(module) + dependenciesByModule.getValue(module)).map { dependency ->
            jarOf(dependency).copyTo(root.resolve("build/tasks/_${dependency}_jarAndroidDebug/$dependency-jvm.jar"))
        }
        return runTests(module, tests, jars, environment)
    }

    fun affectedBy(vararg changedPaths: String): Map<String, String> =
        mapOf("CONVENTIONS_TESTS" to "affected") + changedFiles(*changedPaths)

    fun changedFiles(vararg changedPaths: String): Map<String, String> {
        val list = root.resolve("build/changed-files.txt")
        list.writeText(ChangedFiles.format(changedPaths.map { ChangedFile(ChangeStatus.MODIFIED, it) }))
        return mapOf("CONVENTIONS_CHANGED_FILES" to list.path)
    }

    private fun runTests(module: String, tests: File, jars: List<File>, environment: Map<String, String>) =
        runWithoutGradle(
            classPath = listOf(tests) + jars,
            console = listOf("--scan-class-path=$tests"),
            environment = environment,
            moduleDirectory = root.resolve(module),
        )

    private fun jarOf(module: String): File = root.resolve("build/tasks/_${module}_jarJvm/$module-jvm.jar")

    private fun compile(module: String, sourceDirectory: String, artifact: String, classPath: List<File>): File {
        val sources = root.resolve(module).listFiles().orEmpty()
            .filter { it.name.substringBefore('@') == sourceDirectory }
            .flatMap { directory -> directory.walk().filter { it.extension == "kt" } }
        val classes = artifacts.resolve("$artifact/kotlin-output").apply { mkdirs() }
        compileKotlin(sources, classPath, classes)
        return classes
    }

    private fun pack(classes: File, jar: File) {
        jar.parentFile.mkdirs()
        JarOutputStream(jar.outputStream()).use { output ->
            classes.walk().filter { it.isFile }.forEach { file ->
                output.putNextEntry(JarEntry(file.relativeTo(classes).invariantSeparatorsPath))
                output.write(file.readBytes())
            }
        }
    }
}
