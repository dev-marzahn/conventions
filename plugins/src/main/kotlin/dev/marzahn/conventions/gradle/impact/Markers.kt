package dev.marzahn.conventions.gradle.impact

import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import org.objectweb.asm.tree.AnnotationNode
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.MethodNode

private const val JUNIT3_TEST_PREFIX = "test"
private const val NO_PARAMETERS_AND_NO_RESULT = "()V"
private val TAGGING_ANNOTATIONS = setOf(
    "org/junit/jupiter/api/Tag",
    "org/junit/jupiter/api/Tags",
    "org/junit/experimental/categories/Category",
)

internal data class Markers(val annotations: Set<String>, val tags: Set<String>)

internal class Member(val markers: Markers, val isNamedLikeAJunit3Test: Boolean)

internal fun ClassNode.markers(): Markers = markersIn(visibleAnnotations)

internal fun ClassNode.members(): List<Member> =
    methods.map { Member(markersIn(it.visibleAnnotations), it.isNamedLikeAJunit3Test) } +
        fields.map { Member(markersIn(it.visibleAnnotations), isNamedLikeAJunit3Test = false) }

private val MethodNode.isNamedLikeAJunit3Test: Boolean
    get() = name.startsWith(JUNIT3_TEST_PREFIX) &&
        desc == NO_PARAMETERS_AND_NO_RESULT &&
        access and Opcodes.ACC_PUBLIC != 0

private fun markersIn(annotations: List<AnnotationNode>?): Markers = Markers(
    annotations = annotations.orEmpty().mapTo(mutableSetOf()) { it.className },
    tags = annotations.orEmpty().flatMapTo(mutableSetOf(), ::tagsIn),
)

private val AnnotationNode.className: String
    get() = Type.getType(desc).internalName

private fun tagsIn(annotation: AnnotationNode): List<String> =
    if (annotation.className in TAGGING_ANNOTATIONS) {
        annotation.values.orEmpty().chunked(2).flatMap { (_, value) -> tagsNamedBy(value) }
    } else {
        emptyList()
    }

private fun tagsNamedBy(value: Any?): List<String> = when (value) {
    is AnnotationNode -> tagsIn(value)
    is List<*> -> value.flatMap(::tagsNamedBy)
    is Type -> listOf(value.className)
    is String -> listOf(value)
    else -> emptyList()
}
