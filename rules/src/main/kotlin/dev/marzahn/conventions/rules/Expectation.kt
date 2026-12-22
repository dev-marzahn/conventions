@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtThrowExpression

internal enum class Expectation { NULL, TRUE, FALSE }

internal val preconditions = setOf("assert", "check", "require")
internal val assertionPackages = setOf("kotlin.test", "org.junit", "org.junit.jupiter.api")

private val expectations = mapOf(
    "assertNull" to Expectation.NULL,
    "assertTrue" to Expectation.TRUE,
    "assertFalse" to Expectation.FALSE,
    "isNull" to Expectation.NULL,
    "isTrue" to Expectation.TRUE,
    "isFalse" to Expectation.FALSE,
)
private val equalityAssertions = setOf("assertEquals", "assertSame", "isEqualTo", "isSameAs", "isSameInstanceAs")
private val fluentSubjects = setOf("assertThat", "that")

context(session: KaSession)
internal fun KtCallExpression.expectation(): Expectation? {
    val callee = with(session) { resolveSymbol() }?.callableId ?: return null
    val name = callee.callableName.asString()
    return when (callee.packageName.asString()) {
        "kotlin" -> Expectation.TRUE.takeIf { name in preconditions }
        in assertionPackages -> namedExpectation(name)
        in fluentLibraries -> if (name in fluentSubjects) chainedExpectation() else null
        else -> null
    }
}

internal fun KtExpression.constantExpectation(): Expectation? =
    (KtPsiUtil.deparenthesize(this) as? KtConstantExpression)
        ?.let { constant -> Expectation.entries.find { it.name.lowercase() == constant.text } }

context(session: KaSession)
internal fun KtExpression.fails(): Boolean = when (val end = KtPsiUtil.deparenthesize(this)) {
    is KtThrowExpression -> true
    is KtBlockExpression -> end.statements.lastOrNull()?.fails() == true
    is KtQualifiedExpression -> end.selectorExpression?.fails() == true
    is KtCallExpression -> with(session) {
        val callee = end.resolveSymbol()?.callableId
        end.expressionType?.isNothingType == true ||
            callee?.packageName?.asString() in assertionPackages && callee?.callableName?.asString() == "fail"
    }
    else -> false
}

private fun KtCallExpression.namedExpectation(name: String): Expectation? {
    if (name !in equalityAssertions) return expectations[name]
    return valueArguments.firstNotNullOfOrNull { it.getArgumentExpression()?.constantExpectation() }
}

private fun KtCallExpression.chainedExpectation(): Expectation? =
    generateSequence(this as KtExpression) { it.parent as? KtQualifiedExpression }
        .mapNotNull { (it as? KtQualifiedExpression)?.selectorExpression as? KtCallExpression }
        .firstNotNullOfOrNull { call -> call.calleeExpression?.let { call.namedExpectation(it.text) } }
