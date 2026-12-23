package dev.marzahn.conventions.gradle.impact

private const val JUNIT3_TEST_CASE = "junit/framework/TestCase"
private const val NESTED = "org/junit/jupiter/api/Nested"
private val TEST_ANNOTATIONS = setOf(
    "org/junit/Test",
    "org/junit/experimental/theories/Theory",
    "org/junit/jupiter/api/Test",
    "org/junit/jupiter/api/RepeatedTest",
    "org/junit/jupiter/api/TestFactory",
    "org/junit/jupiter/api/TestTemplate",
    "org/junit/jupiter/params/ParameterizedTest",
    "org/junit/platform/commons/annotation/Testable",
    "com/tngtech/archunit/junit/ArchTest",
)

internal class FastTests(private val graph: ClassGraph, private val excludedTags: Set<String>) {
    fun areRunBy(classFile: ClassFile): Boolean =
        runsOnItsOwn(classFile) &&
            everythingFrom(setOf(classFile), ::nestedTestClassesOf).any(::hasFastTest)

    private fun runsOnItsOwn(classFile: ClassFile): Boolean =
        !classFile.isAbstract && !isNested(classFile) && !isExcluded(classFile)

    private fun nestedTestClassesOf(classFile: ClassFile): List<ClassFile> =
        lineageOf(classFile).flatMap { it.memberClasses }.mapNotNull(::classNamed)
            .filter { !it.isAbstract && isNested(it) && !isExcluded(it) }

    private fun hasFastTest(classFile: ClassFile): Boolean {
        val lineage = lineageOf(classFile)
        val isJunit3 = lineage.any { JUNIT3_TEST_CASE in it.supertypes }
        return lineage.flatMap { it.members }.any { member ->
            val markers = withMetaAnnotations(member.markers)
            val isTest = markers.haveAnnotation(TEST_ANNOTATIONS) || (isJunit3 && member.isNamedLikeAJunit3Test)
            isTest && !markers.haveExcludedTag()
        }
    }

    private fun isNested(classFile: ClassFile): Boolean =
        withMetaAnnotations(classFile.markers).haveAnnotation(setOf(NESTED))

    private fun isExcluded(classFile: ClassFile): Boolean =
        lineageOf(classFile).any { withMetaAnnotations(it.markers).haveExcludedTag() }

    private fun Set<Markers>.haveAnnotation(names: Set<String>): Boolean =
        any { markers -> markers.annotations.any(names::contains) }

    private fun Set<Markers>.haveExcludedTag(): Boolean =
        any { markers -> markers.tags.any(excludedTags::contains) }

    private fun lineageOf(classFile: ClassFile): Set<ClassFile> =
        everythingFrom(setOf(classFile)) { it.supertypes.mapNotNull(::classNamed) }

    private fun withMetaAnnotations(markers: Markers): Set<Markers> =
        everythingFrom(setOf(markers)) { it.annotations.mapNotNull { name -> classNamed(name)?.markers } }

    private fun classNamed(name: String): ClassFile? = graph[name]?.classFile
}

private fun <T> everythingFrom(starts: Set<T>, next: (T) -> Iterable<T>): Set<T> {
    val found = starts.toMutableSet()
    val queue = ArrayDeque(starts)
    while (queue.isNotEmpty()) {
        next(queue.removeFirst()).filterTo(queue, found::add)
    }
    return found
}
