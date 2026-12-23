@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import java.io.File
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol

internal class UnchangedClasses(directories: List<String>) {
    private val directories = directories.map(::File)

    context(session: KaSession)
    fun declare(symbol: KaCallableSymbol): Boolean {
        val jvmClass = symbol.takeIf { it.psi == null }?.jvmClass() ?: return false
        return directories.any { it.resolve("$jvmClass.class").isFile }
    }

    context(session: KaSession)
    private fun KaCallableSymbol.jvmClass(): String? =
        callableId?.classId?.asString()?.replace('.', '$')
            ?: with(session) { containingJvmClassName }?.replace('.', '/')
}
