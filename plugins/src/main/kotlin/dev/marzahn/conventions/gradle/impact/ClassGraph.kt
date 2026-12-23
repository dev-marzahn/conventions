package dev.marzahn.conventions.gradle.impact

internal class ClassInModule(val module: String, val classFile: ClassFile)

internal sealed interface Reached {
    val owner: ClassInModule

    data class Code(override val owner: ClassInModule) : Reached

    data class Constants(override val owner: ClassInModule) : Reached
}

internal class ClassGraph(
    classPath: List<ModuleClassFiles>,
    private val constantUses: ConstantUses,
) {
    private val classes: Map<String, ClassInModule> = buildMap {
        classPath.forEach { module ->
            module.classFiles.forEach { putIfAbsent(it.name, ClassInModule(module.path, it)) }
        }
    }
    private val ownersByConstant: Map<String, List<ClassInModule>> =
        classes.values.flatMap { owner -> owner.classFile.sharedConstants.map { it to owner } }
            .groupBy({ (constant, _) -> constant }, { (_, owner) -> owner })
    private val next: Map<Reached, Set<Reached>> =
        classes.values.flatMap { listOf(Reached.Code(it), Reached.Constants(it)) }.associateWith(::reachedDirectlyFrom)

    val sourceFiles: Set<ModuleSource> =
        classes.values.mapNotNullTo(sortedSetOf(compareBy({ it.module }, { it.name }))) { owner ->
            sourceFileOf(owner)?.let { ModuleSource(owner.module, it) }
        }

    operator fun get(className: String): ClassInModule? = classes[className]

    fun sourceFileOf(owner: ClassInModule): String? =
        generateSequence(owner) { it.classFile.enclosingName?.let(classes::get) }
            .firstNotNullOfOrNull { it.classFile.sourceFile }

    fun distancesFrom(starts: List<Reached>): Map<Reached, Int> {
        val distances = starts.associateWithTo(mutableMapOf()) { 0 }
        val queue = ArrayDeque(distances.keys)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val nextDistance = distances.getValue(current) + 1
            next.getValue(current).forEach { reached ->
                if (distances.putIfAbsent(reached, nextDistance) == null) queue += reached
            }
        }
        return distances
    }

    private fun reachedDirectlyFrom(user: Reached): Set<Reached> {
        val constants = constantsNamedInFileOf(user.owner)
        return when (user) {
            is Reached.Code -> user.owner.classFile.usedClasses.mapNotNull(classes::get)
                .mapTo(constants.toMutableSet()) { Reached.Code(it) }
            is Reached.Constants -> constants
        }
    }

    private fun constantsNamedInFileOf(owner: ClassInModule): Set<Reached> =
        sourceFileOf(owner)?.let(constantUses::namedIn).orEmpty()
            .flatMapTo(mutableSetOf()) { ownersByConstant[it].orEmpty().map(Reached::Constants) }
}
