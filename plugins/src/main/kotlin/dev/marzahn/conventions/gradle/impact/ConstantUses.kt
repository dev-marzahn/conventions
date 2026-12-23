package dev.marzahn.conventions.gradle.impact

import java.io.File

internal class ConstantUses private constructor(private val constantsBySourceFile: Map<String, Set<String>>) {
    fun namedIn(sourceFile: String): Set<String> = constantsBySourceFile[sourceFile].orEmpty()

    fun writeTo(file: File) {
        file.writeText(
            constantsBySourceFile.entries.joinToString("") { (sourceFile, constants) ->
                (listOf(sourceFile) + constants).joinToString("\t", postfix = "\n")
            },
        )
    }

    companion object {
        fun of(sources: Collection<SourceFile>): ConstantUses {
            val constants = sources.flatMapTo(mutableSetOf()) { it.sharedConstants() }
            return ConstantUses(
                sources.groupBy { it.name }
                    .mapValues { (_, sameName) -> sameName.flatMapTo(sortedSetOf()) { it.mentionsOf(constants) } }
                    .filterValues { it.isNotEmpty() }
                    .toSortedMap(),
            )
        }

        fun read(file: File): ConstantUses = ConstantUses(
            file.readLines().map { it.split('\t') }.associate { it.first() to it.drop(1).toSet() },
        )
    }
}
