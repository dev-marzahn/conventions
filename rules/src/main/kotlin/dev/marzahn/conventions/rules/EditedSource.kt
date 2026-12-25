package dev.marzahn.conventions.rules

import com.intellij.openapi.util.TextRange

private const val DEFAULT_VALUE = " = null!!"

internal class EditedSource(original: String, blanked: List<TextRange>, defaultValueOffsets: List<Int>) {
    private val insertedAt = defaultValueOffsets.sorted()

    val text: String = buildString {
        append(original)
        blanked.flatMap { it.startOffset until it.endOffset }
            .filter { this[it] != '\n' }
            .forEach { setCharAt(it, ' ') }
        insertedAt.asReversed().forEach { insert(it, DEFAULT_VALUE) }
    }

    fun originalOffset(offset: Int): Int? {
        val insertionsBefore =
            insertedAt.withIndex().count { (index, at) -> at + index * DEFAULT_VALUE.length <= offset }
        val original = offset - insertionsBefore * DEFAULT_VALUE.length
        val isInsideInsertion = insertionsBefore > 0 && original < insertedAt[insertionsBefore - 1]
        return original.takeUnless { isInsideInsertion }
    }
}
