package dev.marzahn.conventions.gradle.impact

import java.io.File

private const val KONSIST_PACKAGE = "com/lemonappdev/konsist/"
private const val LINES_PER_TEST_CLASS = 5

internal data class ModuleSource(val module: String, val name: String)

internal data class TestReach(
    val testClass: String,
    val distanceBySourceFile: Map<String, Int>,
    val modules: Set<String>,
    val usesKonsist: Boolean,
    val holdsFastTests: Boolean,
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
                val distances = test.distanceBySourceFile.entries.joinToString("\t") { (sourceFile, distance) ->
                    "${indexBySourceFile.getValue(sourceFile)}:$distance"
                }
                writer.appendLine(test.testClass)
                writer.appendLine(test.usesKonsist.toString())
                writer.appendLine(test.holdsFastTests.toString())
                writer.appendLine(test.modules.joinToString("\t"))
                writer.appendLine(distances)
            }
        }
    }

    companion object {
        fun of(
            testClasses: ModuleClassFiles,
            mainClasses: List<ModuleClassFiles>,
            constantUses: ConstantUses,
            excludedTags: Set<String>,
        ): TestImpact {
            val graph = ClassGraph(listOf(testClasses) + mainClasses, constantUses)
            val fastTests = FastTests(graph, excludedTags)
            return TestImpact(
                sourceFiles = graph.sourceFiles,
                testClasses = testClasses.classFiles.groupBy { it.topLevelName }.toSortedMap()
                    .map { (name, classFiles) ->
                        graph.reachOf(name, classFiles, holdsFastTests = classFiles.any(fastTests::areRunBy))
                    },
            )
        }

        fun read(file: File): TestImpact {
            val lines = file.readLines()
            val sourceFiles = lines.takeWhile { it.isNotEmpty() }.map { line ->
                val (module, name) = line.split('\t', limit = 2)
                ModuleSource(module, name)
            }
            val testClasses = lines.drop(sourceFiles.size + 1)
                .chunked(LINES_PER_TEST_CLASS) { (testClass, usesKonsist, holdsFastTests, modules, distances) ->
                    TestReach(
                        testClass = testClass,
                        distanceBySourceFile = distances.columns().associate { entry ->
                            val (index, distance) = entry.split(":").map(String::toInt)
                            sourceFiles[index].name to distance
                        },
                        modules = modules.columns().toSet(),
                        usesKonsist = usesKonsist.toBooleanStrict(),
                        holdsFastTests = holdsFastTests.toBooleanStrict(),
                    )
                }
            return TestImpact(sourceFiles.toSet(), testClasses)
        }

        private fun String.columns(): List<String> = split('\t').filter { it.isNotEmpty() }
    }
}

private fun ClassGraph.reachOf(
    topLevelName: String,
    classFiles: List<ClassFile>,
    holdsFastTests: Boolean,
): TestReach {
    val distances = distancesFrom(classFiles.mapNotNull { get(it.name) }.map(Reached::Code))
    val distanceBySourceFile = sortedMapOf<String, Int>()
    distances.forEach { (reached, distance) ->
        sourceFileOf(reached.owner)?.let { distanceBySourceFile.merge(it, distance, ::minOf) }
    }
    return TestReach(
        testClass = topLevelName.replace('/', '.'),
        distanceBySourceFile = distanceBySourceFile,
        modules = distances.keys.mapTo(sortedSetOf()) { it.owner.module },
        usesKonsist = distances.keys.any { reached ->
            reached.owner.classFile.usedClasses.any { it.startsWith(KONSIST_PACKAGE) }
        },
        holdsFastTests = holdsFastTests,
    )
}
