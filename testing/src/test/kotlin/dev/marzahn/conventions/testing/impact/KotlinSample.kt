package dev.marzahn.conventions.testing.impact

import java.io.File

class KotlinSample(private val dir: File) {
    private val classDirectories = linkedMapOf<String, File>()
    private val sourceFiles = mutableListOf<File>()

    fun module(path: String, vararg sources: Pair<String, String>) {
        classDirectories[path] = compile("$path/main", sources.toMap())
    }

    fun impactOfTests(path: String, vararg sources: Pair<String, String>): TestImpact {
        val testClasses = compile("$path/test", sources.toMap())
        return TestImpact.of(
            testClasses = ModuleClassFiles.read(path, listOf(testClasses)),
            mainClasses = classDirectories.map { (module, classes) -> ModuleClassFiles.read(module, listOf(classes)) },
            constantUses = ConstantUses.of(sourceFiles.map(SourceFile::read)),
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
        compileKotlin(files, classDirectories.values.toList(), classes)
        return classes
    }
}
