@file:OptIn(KaExperimentalApi::class, KaPlatformInterface::class)

package dev.marzahn.conventions.rules

import com.intellij.openapi.util.Key
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaPlatformInterface
import org.jetbrains.kotlin.analysis.api.platform.projectStructure.KaDanglingFileModuleImpl
import org.jetbrains.kotlin.analysis.api.projectStructure.KaDanglingFileResolutionMode
import org.jetbrains.kotlin.analysis.api.projectStructure.KaSourceModule
import org.jetbrains.kotlin.analysis.api.projectStructure.explicitModule
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtPsiFactory

private val separateSidesKey =
    Key.create<MutableMap<KaSourceModule, SeparateExpectsAndActuals?>>("dev.marzahn.conventions.separateSides")

internal fun KaSourceModule.separateExpectsAndActuals(): SeparateExpectsAndActuals? = synchronized(project) {
    val sidesPerModule = project.getUserData(separateSidesKey)
        ?: mutableMapOf<KaSourceModule, SeparateExpectsAndActuals?>()
            .also { project.putUserData(separateSidesKey, it) }
    if (this !in sidesPerModule) {
        val files = psiRoots.filterIsInstance<KtFile>()
        val pairs = files.expectActualPairs()
        sidesPerModule[this] = if (pairs.isEmpty()) null else SeparateExpectsAndActuals(this, files, pairs)
    }
    sidesPerModule[this]
}

internal class SeparateExpectsAndActuals(module: KaSourceModule, files: List<KtFile>, pairs: List<ExpectActualPair>) {
    private val expects = pairs.map { it.expect }.groupBy { it.containingKtFile }
    private val actuals = pairs.map { it.actual }.distinct().groupBy { it.containingKtFile }
    private val defaultValueOffsets = pairs.flatMap { it.parametersWithDefaultOnlyInExpect() }
        .distinct()
        .groupBy({ it.containingKtFile }, { it.textRange.endOffset })

    private val withoutExpects = ModuleCopy(module, files) { file ->
        EditedSource(file.text, expects.rangesIn(file), defaultValueOffsets[file].orEmpty())
    }
    private val withoutActuals = ModuleCopy(module, files) { file ->
        EditedSource(file.text, actuals.rangesIn(file), defaultValueOffsets = emptyList())
    }

    fun compilerErrors(file: KtFile): List<CompilerError> {
        val expectRanges = expects.rangesIn(file)
        val errorsOutsideExpects = withoutExpects.compilerErrors(file)
        if (expectRanges.isEmpty()) return errorsOutsideExpects
        val errorsInExpects = withoutActuals.compilerErrors(file)
            .filter { error -> expectRanges.any { it.contains(error.offset) } }
        return errorsOutsideExpects + errorsInExpects
    }

    private fun Map<KtFile, List<KtDeclaration>>.rangesIn(file: KtFile) = this[file].orEmpty().map { it.textRange }
}

private class ModuleCopy(module: KaSourceModule, files: List<KtFile>, edit: (KtFile) -> EditedSource) {
    private val sources = files.associateWith(edit)
    private val copies = KtPsiFactory(module.project, markGenerated = false, eventSystemEnabled = true)
        .let { factory -> sources.mapValues { (file, source) -> factory.createFile(file.name, source.text) } }

    init {
        val copiedModule =
            KaDanglingFileModuleImpl(copies.values.toList(), module, KaDanglingFileResolutionMode.PREFER_SELF)
        copies.values.forEach { it.explicitModule = copiedModule }
    }

    fun compilerErrors(file: KtFile): List<CompilerError> {
        val source = sources.getValue(file)
        val copy = copies.getValue(file)
        return analyze(copy) { copy.compilerErrors() }
            .mapNotNull { error -> source.originalOffset(error.offset)?.let { error.copy(offset = it) } }
    }
}
