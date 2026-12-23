package dev.marzahn.conventions.gradle.impact

import java.io.File

private const val IDENTIFIER = """[\p{L}_][\p{L}\p{Nd}_]*"""
private const val NAME = """(?:$IDENTIFIER|`[^`\n]+`)"""
private const val COMMENT = """//.*|/\*[\s\S]*?\*/"""
private const val STRING = """"{3}[\s\S]*?"{3}|"(?:[^"\\\n]++|\\.)*+""""
private const val GAP = """(?:\s|$COMMENT)*"""
private val IDENTIFIER_OR_BACKTICKED = Regex("""$IDENTIFIER|`(?=([^`\n]+)`)""")
private val SHARED_CONSTANT = Regex("""(?<!\bprivate )\bconst\b[\s\S]*?\bval\b(?=$GAP($NAME))""")
private val PACKAGE = Regex("""$COMMENT|$STRING|\bpackage\b$GAP($NAME(?:\.$NAME)*)""")

internal fun sourceFileName(packagePath: String, fileName: String): String =
    if (packagePath.isEmpty()) fileName else "$packagePath/$fileName"

internal class SourceFile(val name: String, private val text: String) {
    fun sharedConstants(): Set<String> =
        SHARED_CONSTANT.findAll(text).mapTo(mutableSetOf()) { it.groupValues[1].removeSurrounding("`") }

    fun mentionsOf(names: Set<String>): Set<String> =
        IDENTIFIER_OR_BACKTICKED.findAll(text)
            .map { match -> match.groupValues[1].ifEmpty { match.value } }
            .filterTo(mutableSetOf()) { it in names }

    companion object {
        fun read(file: File): SourceFile {
            val text = file.readText()
            val packageName = PACKAGE.findAll(text).map { it.groupValues[1] }.firstOrNull { it.isNotEmpty() }
                .orEmpty().replace("`", "")
            return SourceFile(sourceFileName(packageName.replace('.', '/'), file.name), text)
        }
    }
}

internal fun constantsNamedIn(sources: List<SourceFile>): Map<String, Set<String>> {
    val constants = sources.flatMapTo(mutableSetOf()) { it.sharedConstants() }
    return sources.groupBy { it.name }
        .mapValues { (_, sameName) -> sameName.flatMapTo(sortedSetOf()) { it.mentionsOf(constants) } }
        .filterValues { it.isNotEmpty() }
        .toSortedMap()
}
