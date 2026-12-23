package dev.marzahn.conventions.gradle.impact

import java.io.File

private const val IDENTIFIER = """[\p{L}_][\p{L}\p{Nd}_]*"""
private const val BACKTICKED = """`[^`\n]+`"""
private const val NAME = """(?:$IDENTIFIER|$BACKTICKED)"""
private const val COMMENT = """//.*|/\*[\s\S]*?\*/"""
private const val STRING = """"{3}[\s\S]*?"{3}|"(?:[^"\\\n]++|\\.)*+""""
private const val CHARACTER = """'(?:\\u[0-9a-fA-F]{4}|\\.|[^'\\\n])'"""
private const val GAP = """(?:\s|$COMMENT)*"""
private val IDENTIFIER_OR_BACKTICKED = Regex("""$IDENTIFIER|`(?=([^`\n]+)`)""")
private val SHARED_CONSTANT = Regex("""(?<!\bprivate )\bconst\b[\s\S]*?\bval\b(?=$GAP($NAME))""")
private val PACKAGE = Regex("""$COMMENT|$STRING|\bpackage\b$GAP($NAME(?:\.$NAME)*)""")
private val FREE_TEXT = Regex("""$COMMENT|$STRING|$CHARACTER|$BACKTICKED""")
private val EXPECT_DECLARATION = declarationMarked("expect")
private val ACTUAL_DECLARATION = declarationMarked("actual")
private val TYPEALIAS_KEYWORD = Regex("""\btypealias\b""")

private fun declarationMarked(modifier: String) =
    Regex("""\b$modifier\s+(?:[a-z]+\s+)*(?:fun|val|var|class|interface|object|typealias)\b""")

internal fun sourceFileName(packagePath: String, fileName: String): String =
    if (packagePath.isEmpty()) fileName else "$packagePath/$fileName"

internal class SourceFile(val name: String, private val text: String) {
    private val textWithoutFreeText by lazy { FREE_TEXT.replace(text, " ") }

    val declaresExpect: Boolean get() = EXPECT_DECLARATION.containsMatchIn(textWithoutFreeText)

    val declaresActual: Boolean get() = ACTUAL_DECLARATION.containsMatchIn(textWithoutFreeText)

    val declaresTypealias: Boolean get() = TYPEALIAS_KEYWORD.containsMatchIn(textWithoutFreeText)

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
