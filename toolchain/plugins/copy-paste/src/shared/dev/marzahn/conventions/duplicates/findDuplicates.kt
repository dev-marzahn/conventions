package dev.marzahn.conventions.duplicates

import java.io.File
import java.security.MessageDigest
import java.util.HexFormat
import net.sourceforge.pmd.cpd.CPDConfiguration
import net.sourceforge.pmd.cpd.CpdAnalysis
import net.sourceforge.pmd.cpd.CpdLexer
import net.sourceforge.pmd.cpd.Match
import net.sourceforge.pmd.cpd.TokenFactory
import net.sourceforge.pmd.lang.LanguagePropertyBundle
import net.sourceforge.pmd.lang.LanguageRegistry
import net.sourceforge.pmd.lang.document.FileId
import net.sourceforge.pmd.lang.kotlin.KotlinLanguageModule

const val MINIMUM_TOKENS = 17

private class RecordingKotlinLanguage : KotlinLanguageModule() {
    private val endOfFile: String? = null
    private val images = mutableListOf<String?>()

    override fun createCpdLexer(bundle: LanguagePropertyBundle): CpdLexer {
        val lexer = super.createCpdLexer(bundle)
        return CpdLexer { document, factory ->
            lexer.tokenize(document, object : TokenFactory by factory {
                override fun recordToken(image: String, line: Int, column: Int, endLine: Int, endColumn: Int) {
                    factory.recordToken(image, line, column, endLine, endColumn)
                    images.add(image)
                }
            })
            images.add(endOfFile)
        }
    }

    fun matchedCode(match: Match): String = buildString {
        val mark = match.firstMark
        repeat(match.tokenCount) { offset ->
            val image = checkNotNull(images.getOrNull(mark.beginTokenIndex + offset)) {
                "Missing CPD token at ${mark.location.fileId.originalPath}:${mark.location.startLine}"
            }
            append(image.length).append(':').append(image)
        }
    }
}

fun findDuplicates(filesInReadingOrder: List<File>, moduleFolder: File): DuplicateReport {
    if (filesInReadingOrder.isEmpty()) return DuplicateReport(emptyList())
    val language = RecordingKotlinLanguage()
    val config = CPDConfiguration(LanguageRegistry.singleton(language)).apply { minimumTileSize = MINIMUM_TOKENS }
    val pathsById = mutableMapOf<FileId, String>()
    val duplicates = mutableListOf<Duplicate>()
    CpdAnalysis.create(config).use { analysis ->
        filesInReadingOrder.forEachIndexed { index, file ->
            val path = file.relativeTo(moduleFolder).invariantSeparatorsPath
            val id = idSortedByPosition(index, path)
            check(analysis.files().addSourceFile(id, file.readText())) { "CPD could not read $path" }
            pathsById[id] = path
        }
        analysis.performAnalysis { result ->
            check(result.processingErrors.isEmpty()) { result.processingErrors.joinToString("\n") }
            result.matches.mapTo(duplicates) { describe(it, language.matchedCode(it), pathsById) }
        }
    }
    return DuplicateReport(duplicates)
}

private fun idSortedByPosition(position: Int, path: String): FileId =
    FileId.fromPathLikeString("${position.toString().padStart(Int.MAX_VALUE.toString().length, '0')}/$path")

private fun describe(match: Match, code: String, pathsById: Map<FileId, String>): Duplicate {
    val locations = match.map { it.location }
    val paths = locations.map { pathsById.getValue(it.fileId) }
    val digest = MessageDigest.getInstance("SHA-256").digest(code.toByteArray())
    val places = paths.zip(locations) { path, location -> "$path:${location.startLine}" }
    return Duplicate(
        key = "${HexFormat.of().formatHex(digest)} ${match.tokenCount} ${paths.sorted().joinToString()}",
        description = "${match.tokenCount} tokens: ${places.joinToString()}",
    )
}
