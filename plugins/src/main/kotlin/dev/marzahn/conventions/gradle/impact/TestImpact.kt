package dev.marzahn.conventions.gradle.impact

import java.io.File

private const val KONSIST_PACKAGE = "com/lemonappdev/konsist/"
private const val LINES_PER_TEST = 4

internal data class TestReach(
    val testClass: String,
    val distanceBySourceFile: Map<String, Int>,
    val modules: Set<String>,
    val usesKonsist: Boolean,
)

internal data class TestImpact(val sourceFiles: Set<String>, val tests: List<TestReach>) {
    fun writeTo(file: File) {
        val indexBySourceFile = sourceFiles.withIndex().associate { (index, sourceFile) -> sourceFile to index }
        file.bufferedWriter().use { writer ->
            sourceFiles.forEach(writer::appendLine)
            writer.appendLine()
            tests.forEach { test ->
                val distances = test.distanceBySourceFile.entries.joinToString(" ") { (sourceFile, distance) ->
                    "${indexBySourceFile.getValue(sourceFile)}:$distance"
                }
                writer.appendLine(test.testClass)
                writer.appendLine(test.usesKonsist.toString())
                writer.appendLine(test.modules.joinToString("\t"))
                writer.appendLine(distances)
            }
        }
    }

    companion object {
        fun of(
            testClasses: ModuleClassFiles,
            mainClasses: List<ModuleClassFiles>,
            constantsBySourceFile: Map<String, Set<String>>,
        ): TestImpact {
            val graph = ClassGraph(listOf(testClasses) + mainClasses, constantsBySourceFile)
            val fastTests = FastTests(graph)
            val tests = testClasses.classFiles.groupBy { it.topLevelName }.toSortedMap()
                .filterValues { classFiles -> classFiles.any(fastTests::areIn) }
                .map { (name, classFiles) -> graph.reachOf(name, classFiles.mapNotNull { graph[it.name] }) }
            return TestImpact(graph.sourceFiles, tests)
        }

        fun read(file: File): TestImpact {
            val lines = file.readLines()
            val sourceFiles = lines.takeWhile { it.isNotEmpty() }
            val tests = lines.drop(sourceFiles.size + 1)
                .chunked(LINES_PER_TEST) { (testClass, usesKonsist, modules, distances) ->
                    TestReach(
                        testClass = testClass,
                        distanceBySourceFile = distances.split(" ").associate { entry ->
                            val (index, distance) = entry.split(":").map(String::toInt)
                            sourceFiles[index] to distance
                        },
                        modules = modules.split("\t").toSet(),
                        usesKonsist = usesKonsist.toBooleanStrict(),
                    )
                }
            return TestImpact(sourceFiles.toSet(), tests)
        }
    }
}

private fun ClassGraph.reachOf(topLevelName: String, starts: List<ClassInModule>): TestReach {
    val distances = distancesFrom(starts)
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
    )
}
