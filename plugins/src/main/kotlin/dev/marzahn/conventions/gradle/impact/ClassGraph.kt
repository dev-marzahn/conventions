package dev.marzahn.conventions.gradle.impact

internal class ClassInModule(val module: String, val classFile: ClassFile)

internal sealed interface Reached {
    val owner: ClassInModule

    data class Code(override val owner: ClassInModule) : Reached

    data class Constants(override val owner: ClassInModule) : Reached
}

internal class ClassGraph(
    classPath: List<ModuleClassFiles>,
    private val constantsBySourceFile: Map<String, Set<String>>,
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

    val sourceFiles: Set<String> = classes.values.mapNotNullTo(sortedSetOf(), ::sourceFileOf)

    operator fun get(className: String): ClassInModule? = classes[className]

    fun classFilesNamed(classNames: List<String>): List<ClassFile> = classNames.mapNotNull { classes[it]?.classFile }

    fun withSupertypes(classFile: ClassFile): Set<ClassFile> =
        closure(listOf(classFile)) { classFilesNamed(it.supertypes) }

    fun withMetaAnnotations(annotations: List<AnnotationUse>): List<AnnotationUse> =
        annotations +
            closure(annotationClasses(annotations)) { annotationClasses(it.annotations) }.flatMap { it.annotations }

    private fun annotationClasses(annotations: List<AnnotationUse>): List<ClassFile> =
        classFilesNamed(annotations.map { it.className })

    fun sourceFileOf(owner: ClassInModule): String? =
        generateSequence(owner) { it.classFile.enclosingName?.let(classes::get) }
            .firstNotNullOfOrNull { it.classFile.sourceFile }

    fun distancesFrom(starts: List<ClassInModule>): Map<Reached, Int> {
        val distances = mutableMapOf<Reached, Int>()
        starts.associateTo(distances) { Reached.Code(it) to 0 }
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
        constantsBySourceFile[sourceFileOf(owner)].orEmpty()
            .flatMapTo(mutableSetOf()) { ownersByConstant[it].orEmpty().map(Reached::Constants) }
}

internal fun closure(starts: List<ClassFile>, next: (ClassFile) -> List<ClassFile>): Set<ClassFile> {
    val found = mutableSetOf<ClassFile>()
    val queue = ArrayDeque(starts)
    while (queue.isNotEmpty()) {
        val current = queue.removeFirst()
        if (found.add(current)) queue += next(current)
    }
    return found
}
