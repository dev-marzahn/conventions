package dev.marzahn.conventions.duplicates

import java.io.File

class Duplicate(val key: String, val description: String)

class DuplicateReport(private val duplicates: List<Duplicate>) {
    val size: Int get() = duplicates.size

    fun newSince(baseline: List<String>): DuplicateReport {
        val known = baseline.groupingBy { it }.eachCount().toMutableMap()
        return DuplicateReport(
            duplicates.filter { duplicate ->
                val remaining = known.getOrDefault(duplicate.key, 0)
                if (remaining > 0) known[duplicate.key] = remaining - 1
                remaining == 0
            },
        )
    }

    fun withKeys(transform: (String) -> String): DuplicateReport =
        DuplicateReport(duplicates.map { Duplicate(transform(it.key), it.description) })

    fun failureIfAny(): String? = duplicates.takeIf { it.isNotEmpty() }
        ?.joinToString("\n", prefix = "CPD found ${duplicates.size} new Kotlin duplicates:\n") { it.description }

    fun writeTo(report: File) = report.writeText(duplicates.joinToString("") { "${it.key}\t${it.description}\n" })

    fun writeBaselineTo(baseline: File) =
        baseline.writeText(duplicates.map { it.key }.sorted().joinToString("") { "$it\n" })

    companion object {
        fun readFrom(report: File): DuplicateReport = DuplicateReport(
            report.readLines().map { Duplicate(it.substringBefore('\t'), it.substringAfter('\t')) },
        )
    }
}

fun readBaseline(baseline: File): List<String> = if (baseline.exists()) baseline.readLines() else emptyList()
