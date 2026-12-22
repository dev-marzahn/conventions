@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import com.intellij.psi.PsiElement
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtPrefixExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtValueArgument

private val equalities = setOf(KtTokens.EQEQ, KtTokens.EQEQEQ)
private val inequalities = setOf(KtTokens.EXCLEQ, KtTokens.EXCLEQEQEQ)
private val connectives = setOf(KtTokens.ANDAND, KtTokens.OROR)

context(_: KaSession)
internal fun TimedOutValue.isExpectedByNegation(negation: KtPrefixExpression): Boolean =
    negation.operationToken == KtTokens.EXCL && isExpectedAs(value == Expectation.FALSE, negation)

context(_: KaSession)
internal fun TimedOutValue.isExpectedByOperation(operation: KtBinaryExpression, use: PsiElement): Boolean {
    val isLeft = operation.left == use
    val constant = (if (isLeft) operation.right else operation.left)?.constantExpectation()
    return when (operation.operationToken) {
        in connectives -> isExpectedAt(operation)
        in equalities -> constant != null && isExpectedAs(value == constant, operation)
        in inequalities -> constant != null && isExpectedAs(value != constant, operation)
        KtTokens.ELVIS -> isExpectedByFallback(operation, if (isLeft) constant else value)
        KtTokens.EQ -> !isLeft && isExpectedByAssigned(operation)
        else -> false
    }
}

context(_: KaSession)
private fun TimedOutValue.isExpectedByFallback(operation: KtBinaryExpression, result: Expectation?): Boolean =
    if (result != null) copy(value = result).isExpectedAt(operation)
    else operation.right?.returns() == true && operation.isFollowedByFailure()

context(_: KaSession)
private fun TimedOutValue.isExpectedAs(outcome: Boolean, operation: PsiElement): Boolean =
    copy(value = if (outcome) Expectation.TRUE else Expectation.FALSE).isExpectedAt(operation)

context(session: KaSession)
private fun TimedOutValue.isExpectedByAssigned(assignment: KtBinaryExpression): Boolean {
    val target = assignment.left as? KtNameReferenceExpression
    val property = with(session) { target?.resolveSymbol() }?.psi as? KtProperty
    return property?.isLocal == true && isExpectedByReader(property, property.parent)
}

context(_: KaSession)
internal fun TimedOutValue.isExpectedByCall(call: KtCallExpression, argument: KtValueArgument): Boolean {
    if (call.callableName() != "kotlin.with") return call.expectation() == value
    val lambda = call.valueArguments.last().getArgumentExpression() as? KtLambdaExpression
    return argument == call.valueArguments.first() && lambda != null &&
        isExpectedByReader(lambda.functionLiteral, lambda)
}

context(session: KaSession)
internal fun TimedOutValue.isExpectedByMember(access: KtQualifiedExpression): Boolean {
    val call = access.selectorExpression as? KtCallExpression
    val name = call?.callableName()
    val lambda = call?.valueArguments?.lastOrNull()?.getArgumentExpression() as? KtLambdaExpression
    val isSkipped = access is KtSafeQualifiedExpression
    val keepsValue = isSkipped || name in passThroughScopeCalls
    val isUsed = with(session) { access.isUsedAsExpression }
    return when {
        keepsValue && isUsed && isExpectedAt(access) -> true
        lambda == null || name !in scopeCalls -> false
        isSkipped -> lambda.bodyExpression?.fails() == true
        else -> isExpectedByReader(lambda.functionLiteral, lambda)
    }
}
