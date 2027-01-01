package dev.marzahn.conventions.testing.selection

import java.io.File

enum class ChangeStatus(val letter: String) {
    ADDED("A"),
    MODIFIED("M"),
    DELETED("D"),
}

data class ChangedFile(val status: ChangeStatus, val path: String)

object ChangedFiles {
    fun read(file: File): List<ChangedFile> = parse(file.readText())

    fun parse(text: String): List<ChangedFile> =
        text.split('\n').filter { it.isNotEmpty() }.map { line ->
            val (letter, path) = line.split('\t', limit = 2)
            ChangedFile(ChangeStatus.entries.single { it.letter == letter }, path)
        }

    fun format(files: List<ChangedFile>): String =
        files.sortedBy { it.path }.joinToString("") { "${it.status.letter}\t${it.pathOnOneLine()}\n" }

    private fun ChangedFile.pathOnOneLine(): String {
        require('\n' !in path) {
            "The list of changed files has one file per line, so no file name can hold a line break. " +
                "Rename this file or let git ignore it: $path"
        }
        return path
    }
}
