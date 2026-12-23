package dev.marzahn.conventions.gradle.selection

import dev.marzahn.conventions.gradle.impact.ModuleSource

internal class ChangeReach(
    private val build: BuildLayout,
    private val sources: SourceIndex,
    private val compiledSources: Set<ModuleSource>,
) {
    fun of(changedPaths: List<String>): Set<Reach> = changedPaths.flatMapTo(mutableSetOf(), ::reachOf)

    private fun reachOf(path: String): List<Reach> = when {
        build.isCopyPasteBaseline(path) -> emptyList()
        build.configuresTheBuild(path) -> listOf(Reach.EveryTest)
        path.endsWith(".kt") -> reachOfSource(path) + Reach.KonsistTests
        path.endsWith(".java") -> reachOfSource(path)
        else -> reachOfModuleHolding(path)
    }

    private fun reachOfSource(path: String): List<Reach> {
        val source = sources[path] ?: return reachOfModuleCompiling(path)
        val actuals = actualsOnATestClassPath(source)
        val hasOnlyExpects = actuals.isNotEmpty() && !hasClass(source) && !source.declaresTypealias
        val changed = if (hasOnlyExpects) actuals else actuals + source
        return changed.flatMap(::reachOfDeclarationsIn)
    }

    private fun reachOfDeclarationsIn(source: IndexedSource): List<Reach> = buildList {
        val hasClass = hasClass(source)
        if (hasClass) add(Reach.CompiledSource(source.name))
        if (!hasClass || source.declaresTypealias) addAll(reachOfModuleCompiling(source.path))
    }

    private fun reachOfModuleCompiling(path: String): List<Reach> =
        if (build.isOnlyInDeviceTests(path)) emptyList() else reachOfModuleHolding(path)

    private fun reachOfModuleHolding(path: String): List<Reach> =
        listOfNotNull(build.moduleOf(path)?.let(Reach::Module))

    private fun hasClass(source: IndexedSource): Boolean =
        build.moduleOf(source.path)?.let { ModuleSource(it, source.name) in compiledSources } == true

    private fun actualsOnATestClassPath(source: IndexedSource): List<IndexedSource> {
        if (!source.declaresExpect) return emptyList()
        val module = build.moduleOf(source.path)
        return sources.sources.filter {
            it.declaresActual &&
                it.packagePath == source.packagePath &&
                build.moduleOf(it.path) == module &&
                (hasClass(it) || it.declaresTypealias)
        }
    }
}
