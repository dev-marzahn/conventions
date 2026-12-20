@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.resolution.KaFunctionCall
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression

internal data class Equality(val expected: KtExpression, val actual: KtExpression)

private val fluentFactories = mapOf(
    "org.assertj.core.api" to setOf(
        "Assertions.assertThat", "AssertionsForClassTypes.assertThat", "AssertionsForInterfaceTypes.assertThat",
    ),
    "com.google.common.truth" to setOf("Truth.assertThat", "StandardSubjectBuilder.that"),
)

private val equalityNames = setOf("assertEquals", "isEqualTo")

internal fun KtCallExpression.mayBeEquality(): Boolean {
    val name = (calleeExpression as? KtNameReferenceExpression)?.getReferencedName() ?: return false
    return name in equalityNames ||
        containingKtFile.findImportByAlias(name)?.importedFqName?.shortName()?.asString() in equalityNames
}

context(session: KaSession)
internal fun KtCallExpression.equality(): Equality? = with(session) {
    val call = resolveCall() ?: return@with null
    val id = call.signature.symbol.callableId ?: return@with null
    when (id.asSingleFqName().asString()) {
        "kotlin.test.assertEquals" -> call.operands("expected", "actual")
        "org.junit.Assert.assertEquals" -> call.junitOperands(session)
        else -> {
            if (id.callableName.asString() != "isEqualTo") return@with null
            val expected = call.valueArgumentMapping.keys.singleOrNull() ?: return@with null
            assertedValue(id.packageName.asString())?.let { Equality(expected, it) }
        }
    }
}

private fun KtCallExpression.receiverCall(): KtCallExpression? {
    val parentCall = parent as? KtDotQualifiedExpression
    if (parentCall == null || parentCall.selectorExpression != this) return null
    val receiver = parentCall.receiverExpression
    return ((receiver as? KtDotQualifiedExpression)?.selectorExpression ?: receiver) as? KtCallExpression
}

context(session: KaSession)
private fun KtCallExpression.assertedValue(library: String): KtExpression? = with(session) {
    val factories = fluentFactories[library] ?: return@with null
    for (receiver in generateSequence(receiverCall()) { it.receiverCall() }) {
        val call = receiver.resolveCall() ?: return@with null
        val id = call.signature.symbol.callableId ?: return@with null
        if (id.packageName.asString() != library) break
        if ("${id.className}.${id.callableName}" in factories) return@with call.valueArgumentMapping.keys.singleOrNull()
    }
    null
}

private fun KaFunctionCall<*>.junitOperands(session: KaSession): Equality? {
    val parameters = signature.symbol.valueParameters
    val offset = if (with(session) { parameters.first().returnType.lowerBoundIfFlexible().isStringType }) 1 else 0
    return operands(parameters[offset].name.asString(), parameters[offset + 1].name.asString())
}

private fun KaFunctionCall<*>.operands(expected: String, actual: String): Equality? {
    val arguments = valueArgumentMapping.entries.associate { it.value.symbol.name.asString() to it.key }
    val left = arguments[expected]
    val right = arguments[actual]
    return if (left != null && right != null) Equality(left, right) else null
}
