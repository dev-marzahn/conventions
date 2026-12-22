@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.symbols.KaFunctionSymbol
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCatchClause
import org.jetbrains.kotlin.psi.KtContainerNode
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtLabeledExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtPrefixExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.psi.KtTryExpression
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.KtWhenConditionWithExpression
import org.jetbrains.kotlin.psi.KtWhenEntry
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.getQualifiedExpressionForSelectorOrThis

private val blockResultCalls =
    resultScopeCalls + callerContextCalls + setOf(RUN_BLOCKING, "kotlin.io.use", "kotlin.use")

internal data class TimedOutValue(val value: Expectation, val followed: Set<KtDeclaration> = emptySet())

context(_: KaSession)
internal fun KtCallExpression.expectsTimeout(): Boolean = TimedOutValue(Expectation.NULL).isExpectedAt(this)

context(_: KaSession)
internal fun TimedOutValue.isExpectedAt(use: PsiElement): Boolean = when (val parent = use.parent) {
    is KtPrefixExpression -> isExpectedByNegation(parent)
    is KtBinaryExpression -> isExpectedByOperation(parent, use)
    is KtQualifiedExpression ->
        if (parent.selectorExpression == use) isExpectedAt(parent) else isExpectedByMember(parent)
    is KtValueArgument -> (parent.parent.parent as? KtCallExpression)?.let { isExpectedByCall(it, parent) } == true
    is KtContainerNode, is KtWhenExpression, is KtWhenConditionWithExpression -> isExpectedByControl(parent, use)
    is KtBlockExpression -> parent.statements.last() != use || isExpectedAsResult(parent)
    is KtDeclaration, is KtReturnExpression -> isExpectedByReceiver(parent)
    is KtParenthesizedExpression, is KtLabeledExpression, is KtTryExpression, is KtCatchClause, is KtWhenEntry,
    is KtThisExpression -> isExpectedAt(parent)
    else -> false
}

context(session: KaSession)
private fun TimedOutValue.isExpectedByReceiver(receiver: PsiElement): Boolean = when (receiver) {
    is KtProperty -> receiver.isLocal && isExpectedByReader(receiver, receiver.parent)
    is KtNamedFunction -> isExpectedByCaller(receiver)
    is KtFunctionLiteral -> isExpectedByLambda(receiver)
    is KtReturnExpression ->
        with(session) { receiver.resolveSymbol() }?.psi?.let { isExpectedByReceiver(it) } == true
    else -> false
}

context(_: KaSession)
private fun TimedOutValue.isExpectedAsResult(block: KtBlockExpression): Boolean = when (val owner = block.parent) {
    is KtFunctionLiteral -> isExpectedByLambda(owner)
    is KtContainerNode, is KtWhenEntry, is KtCatchClause, is KtTryExpression -> isExpectedAt(block)
    else -> true
}

context(session: KaSession)
internal fun TimedOutValue.isExpectedByReader(source: KtDeclaration, scope: PsiElement): Boolean = with(session) {
    if (source in followed) return@with false
    val sources = setOf(source) + (source as? KtFunctionLiteral)?.valueParameters.orEmpty()
    val next = copy(followed = followed + source)
    PsiTreeUtil.collectElementsOfType(scope, KtNameReferenceExpression::class.java)
        .any { it.resolveSymbol()?.psi in sources && next.isExpectedAt(it) }
}

context(session: KaSession)
private fun TimedOutValue.isExpectedByCaller(function: KtNamedFunction): Boolean = with(session) {
    if (function in followed) return@with false
    val next = copy(followed = followed + function)
    PsiTreeUtil.collectElementsOfType(function.containingKtFile, KtCallExpression::class.java)
        .filter { it.calleeExpression?.text == function.name }
        .any { it.resolveSymbol()?.psi == function && next.isExpectedAt(it) }
}

context(session: KaSession)
private fun TimedOutValue.isExpectedByLambda(literal: KtFunctionLiteral): Boolean {
    val call = (literal.parent as KtLambdaExpression).enclosingCall()
    return when {
        with(session) { (literal.symbol as? KaFunctionSymbol)?.returnType?.isUnitType } == true -> true
        call == null -> false
        call.callableName() in blockResultCalls -> isExpectedAt(call)
        call.callableName() == "kotlinx.coroutines.async" -> call.awaits().any { isExpectedAt(it) }
        else -> call.expectation() == value
    }
}

context(_: KaSession)
private fun KtCallExpression.awaits(): List<KtExpression> {
    val deferred = getQualifiedExpressionForSelectorOrThis()
    val holder = deferred.parent as? KtProperty
    val uses = holder?.parent?.collectDescendantsOfType<KtNameReferenceExpression> { it.variable() == holder }
        ?: listOf(deferred)
    return uses.mapNotNull { it.parent as? KtQualifiedExpression }.filter {
        (it.selectorExpression as? KtCallExpression)?.callableName() == "kotlinx.coroutines.Deferred.await"
    }
}
