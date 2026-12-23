package dev.marzahn.conventions.gradle.impact

import java.io.File

private const val KONSIST_PACKAGE = "com/lemonappdev/konsist/"
private const val LINES_PER_TEST_CLASS = 4

internal data class ModuleSource(val module: String, val name: String)

internal data class TestReach(
    val testClass: String,
    val sourceFiles: Set<String>,
    val modules: Set<String>,
    val usesKonsist: Boolean,
)

internal data class TestImpact(
    val sourceFiles: Set<ModuleSource>,
    val testClasses: List<TestReach>,
) {
    fun writeTo(file: File) {
        val indexBySourceFile = sourceFiles.withIndex().associate { (index, sourceFile) -> sourceFile.name to index }
        file.bufferedWriter().use { writer ->
            sourceFiles.forEach { writer.appendLine("${it.module}\t${it.name}") }
            writer.appendLine()
            testClasses.forEach { test ->
                writer.appendLine(test.testClass)
                writer.appendLine(test.usesKonsist.toString())
                writer.appendLine(test.modules.joinToString("\t"))
                writer.appendLine(test.sourceFiles.joinToString("\t") { indexBySourceFile.getValue(it).toString() })
            }
        }
    }

    companion object {
        fun of(
            testClasses: ModuleClassFiles,
            mainClasses: List<ModuleClassFiles>,
            constantUses: ConstantUses,
        ): TestImpact {
            val graph = ClassGraph(listOf(testClasses) + mainClasses, constantUses)
            return TestImpact(
                sourceFiles = graph.sourceFiles,
                testClasses = testClasses.classFiles.groupBy { it.topLevelName }.toSortedMap()
                    .map { (name, classFiles) -> graph.reachOf(name, classFiles) },
            )
        }

        fun read(file: File): TestImpact {
            val lines = file.readLines()
            val sourceFiles = lines.takeWhile { it.isNotEmpty() }.map { line ->
                val (module, name) = line.split('\t', limit = 2)
                ModuleSource(module, name)
            }
            val testClasses = lines.drop(sourceFiles.size + 1)
                .chunked(LINES_PER_TEST_CLASS) { (testClass, usesKonsist, modules, sourceFileIndexes) ->
                    TestReach(
                        testClass = testClass,
                        sourceFiles = sourceFileIndexes.columns().map { sourceFiles[it.toInt()].name }.toSet(),
                        modules = modules.columns().toSet(),
                        usesKonsist = usesKonsist.toBooleanStrict(),
                    )
                }
            return TestImpact(sourceFiles.toSet(), testClasses)
        }

        private fun String.columns(): List<String> = split('\t').filter { it.isNotEmpty() }
    }
}

private fun ClassGraph.reachOf(topLevelName: String, classFiles: List<ClassFile>): TestReach {
    val reached = reachedFrom(classFiles.mapNotNull { get(it.name) }.map(Reached::Code)).map { it.owner }
    return TestReach(
        testClass = topLevelName.replace('/', '.'),
        sourceFiles = reached.mapNotNullTo(sortedSetOf(), ::sourceFileOf),
        modules = reached.mapTo(sortedSetOf()) { it.module },
        usesKonsist = reached.any { owner -> owner.classFile.usedClasses.any { it.startsWith(KONSIST_PACKAGE) } },
    )
}
