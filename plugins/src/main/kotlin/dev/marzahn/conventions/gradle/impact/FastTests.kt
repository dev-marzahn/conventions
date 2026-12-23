package dev.marzahn.conventions.gradle.impact

import dev.marzahn.conventions.gradle.HEAVY_CATEGORY
import dev.marzahn.conventions.gradle.HEAVY_TAG

private const val TAG_ANNOTATION = "org/junit/jupiter/api/Tag"
private const val NESTED_ANNOTATION = "org/junit/jupiter/api/Nested"
private const val CATEGORY_ANNOTATION = "org/junit/experimental/categories/Category"
private val LANGUAGE_PACKAGES = listOf("java/", "kotlin/")

internal class FastTests(private val graph: ClassGraph) {
    fun areIn(testClass: ClassFile): Boolean =
        !testClass.isAbstract &&
            testClass.withClassesItInheritsTagsFrom().none { it.isHeavy() } &&
            testClass.withInheritedAndNestedClasses().any { it.mayDeclareFastTest() }

    private fun ClassFile.mayDeclareFastTest(): Boolean =
        superclass?.let(::isFromLibrary) == true ||
            annotationsByMethod.map(graph::withMetaAnnotations).any { method ->
                method.any { isFromLibrary(it.className) } && method.none { it.isHeavy() }
            }

    private fun isFromLibrary(className: String): Boolean =
        graph[className] == null && LANGUAGE_PACKAGES.none(className::startsWith)

    private fun ClassFile.isHeavy(): Boolean =
        graph.withMetaAnnotations(graph.withSupertypes(this).flatMap { it.annotations }).any { it.isHeavy() }

    private fun ClassFile.withClassesItInheritsTagsFrom(): Sequence<ClassFile> =
        generateSequence(this) { current ->
            current.enclosingName?.takeIf { current.isNestedTest() }?.let { graph[it] }?.classFile
        }

    private fun ClassFile.withInheritedAndNestedClasses(): Set<ClassFile> =
        closure(listOf(this)) { graph.classFilesNamed(it.supertypes) + it.fastNestedTests() }

    private fun ClassFile.fastNestedTests(): List<ClassFile> =
        graph.classFilesNamed(memberClasses).filter { it.isNestedTest() && !it.isHeavy() }

    private fun ClassFile.isNestedTest(): Boolean =
        graph.withMetaAnnotations(annotations).any { it.className == NESTED_ANNOTATION }
}

private fun AnnotationUse.isHeavy(): Boolean = when (className) {
    TAG_ANNOTATION -> HEAVY_TAG in values
    CATEGORY_ANNOTATION -> HEAVY_CATEGORY in values
    else -> false
}
