package dev.marzahn.conventions.gradle.selection

import dev.marzahn.conventions.gradle.impact.SourceFile
import java.io.File

private const val COLUMNS = 5

internal data class IndexedSource(
    val path: String,
    val name: String,
    val declaresExpect: Boolean,
    val declaresActual: Boolean,
    val declaresTypealias: Boolean,
) {
    val packagePath: String = name.substringBeforeLast('/', missingDelimiterValue = "")
}

internal class SourceIndex(val sources: List<IndexedSource>) {
    private val sourceByPath = sources.associateBy { it.path }

    operator fun get(path: String): IndexedSource? = sourceByPath[path]

    fun writeTo(file: File) {
        file.writeText(
            sources.sortedBy { it.path }.joinToString("") { source ->
                listOf(
                    source.name,
                    source.declaresExpect,
                    source.declaresActual,
                    source.declaresTypealias,
                    source.path,
                ).joinToString("\t", postfix = "\n")
            },
        )
    }

    companion object {
        fun of(sourceByPath: Map<String, SourceFile>): SourceIndex = SourceIndex(
            sourceByPath.map { (path, source) ->
                IndexedSource(
                    path = path,
                    name = source.name,
                    declaresExpect = source.declaresExpect,
                    declaresActual = source.declaresActual,
                    declaresTypealias = source.declaresTypealias,
                )
            },
        )

        fun read(file: File): SourceIndex = SourceIndex(
            file.readLines().map { line ->
                val (name, declaresExpect, declaresActual, declaresTypealias, path) = line.split('\t', limit = COLUMNS)
                IndexedSource(
                    path = path,
                    name = name,
                    declaresExpect = declaresExpect.toBooleanStrict(),
                    declaresActual = declaresActual.toBooleanStrict(),
                    declaresTypealias = declaresTypealias.toBooleanStrict(),
                )
            },
        )
    }
}
