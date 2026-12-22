@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBreakExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtLabeledExpression
import org.jetbrains.kotlin.psi.KtLoopExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtThrowExpression
import org.jetbrains.kotlin.psi.KtWhenConditionWithExpression
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.KtWhileExpressionBase
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.getQualifiedElementSelector
import org.jetbrains.kotlin.psi.psiUtil.parents

private val assignments = setOf(KtTokens.EQ, KtTokens.PLUSEQ, KtTokens.MINUSEQ)

internal class LoopChecks(private val exits: List<KtExpression>, private val valuesRead: Set<KtExpression>) {
    val expressions = exits + valuesRead

    context(_: KaSession)
    fun readRealClock(): Boolean =
        exits.any { it.readsRealClock() } || valuesRead.any { it.holdsNumberOrTime() && it.readsRealClock() }
}

context(_: KaSession)
internal fun KtWhileExpressionBase.checksIn(exits: List<KtExpression>) = LoopChecks(exits, valuesReadBy(exits))

context(_: KaSession)
internal fun KtWhileExpressionBase.exits(): List<KtExpression> {
    val candidates = outsideReportedLoops()
    val guards = candidates.filter { it.leaves(this) }
        .flatMap { jump -> jump.parents.takeWhile { it != this }.flatMap { it.conditions() } }
    val assertions = candidates.filterIsInstance<KtCallExpression>()
        .filter { it.expectation() in setOf(Expectation.TRUE, Expectation.FALSE) }
        .flatMap { check -> check.valueArguments.mapNotNull { it.getArgumentExpression() } }
    return (listOfNotNull(condition) + guards + assertions).distinct()
}

context(_: KaSession)
private fun KtWhileExpressionBase.outsideReportedLoops(): List<KtExpression> =
    collectDescendantsOfType(canGoInside = {
        it == this || it !is KtWhileExpressionBase || !it.pollsOnRealDeadline()
    })

context(session: KaSession)
internal fun KtExpression.variable(): PsiElement? {
    val name = KtPsiUtil.deparenthesize(this)?.getQualifiedElementSelector() as? KtNameReferenceExpression
    return with(session) { name?.resolveSymbol() }?.psi
}

context(_: KaSession)
internal fun KtWhileExpressionBase.valuesReadBy(expressions: List<KtExpression>): Set<KtExpression> {
    val values = linkedSetOf<KtExpression>()
    val unread = ArrayDeque(expressions)
    while (unread.isNotEmpty()) {
        unread += unread.removeFirst().collectDescendantsOfType<KtNameReferenceExpression>()
            .mapNotNull { it.variable() }
            .flatMap { valuesOf(it) }
            .filter { values.add(it) }
    }
    return values
}

context(_: KaSession)
private fun KtWhileExpressionBase.valuesOf(variable: PsiElement): List<KtExpression> {
    val initial = when (variable) {
        is KtProperty -> variable.initializer
        is KtDestructuringDeclarationEntry -> (variable.parent as? KtDestructuringDeclaration)?.source()
        is KtParameter -> variable.scopeReceiver()
        is KtFunctionLiteral -> variable.scopeReceiver()
        else -> null
    }
    val assigned = collectDescendantsOfType<KtBinaryExpression> { it.assigns(variable) }.mapNotNull { it.right }
    return listOfNotNull(initial?.takeIf { PsiTreeUtil.isAncestor(this, it, true) }) + assigned
}

context(_: KaSession)
private fun KtBinaryExpression.assigns(variable: PsiElement): Boolean {
    val target = left?.takeIf { operationToken in assignments && it.variable() == variable }
    return target != null && (operationToken == KtTokens.EQ || target.holdsNumberOrTime())
}

context(session: KaSession)
private fun KtExpression.leaves(loop: KtLoopExpression): Boolean = when (this) {
    is KtBreakExpression -> targetLoop()?.let { PsiTreeUtil.isAncestor(it, loop, false) } == true
    is KtReturnExpression ->
        with(session) { resolveSymbol() }?.psi?.let { PsiTreeUtil.isAncestor(it, loop, true) } == true
    is KtThrowExpression, is KtCallExpression -> fails()
    else -> false
}

private fun KtBreakExpression.targetLoop(): KtLoopExpression? {
    val label = getLabelName()
    return parents.filterIsInstance<KtLoopExpression>()
        .firstOrNull { label == null || (it.parent as? KtLabeledExpression)?.getLabelName() == label }
}

private fun PsiElement.conditions(): List<KtExpression> = when (this) {
    is KtIfExpression -> listOfNotNull(condition)
    is KtSafeQualifiedExpression -> listOf(receiverExpression)
    is KtWhenExpression -> {
        val cases = entries.flatMap { it.conditions.asList() }.filterIsInstance<KtWhenConditionWithExpression>()
        listOfNotNull(subjectExpression) + cases.mapNotNull { it.expression }
    }
    else -> emptyList()
}
