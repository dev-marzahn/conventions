@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import com.intellij.psi.PsiElement
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCatchClause
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtLambdaArgument
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtLoopExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtUnaryExpression
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.KtWhileExpressionBase
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.getQualifiedExpressionForSelector
import org.jetbrains.kotlin.psi.psiUtil.parents

private val unarySteps = setOf(KtTokens.PLUSPLUS, KtTokens.MINUSMINUS)
private val stepAssignments = setOf(KtTokens.PLUSEQ, KtTokens.MINUSEQ)
private val stepFunctions = setOf("inc", "dec", "plus", "minus")
private val removals = setOf(
    "next", "removeFirst", "removeFirstOrNull", "removeLast", "removeLastOrNull", "removeAt", "remove",
    "poll", "pollFirst", "pollLast", "pop",
)
private val testTimeSource = ClassId.topLevel(FqName("kotlin.time.TestTimeSource"))

context(_: KaSession)
internal fun KtWhileExpressionBase.advancesTowardsExit(checks: LoopChecks): Boolean {
    val everyRound = body?.partsRunEveryTime().orEmpty()
    return isCounted(everyRound, checks) || everyRound.any { it.advancesTestTime() } || drains(everyRound, checks)
}

context(_: KaSession)
private fun KtWhileExpressionBase.isCounted(everyRound: List<KtExpression>, checks: LoopChecks): Boolean {
    val steps = everyRound + checks.expressions.flatMap { it.collectDescendantsOfType<KtUnaryExpression>() }
    val counters = steps.mapNotNullTo(mutableSetOf()) { steppedVariable(it) }
    return counters.isNotEmpty() && checks.expressions.any { check ->
        check.collectDescendantsOfType<KtNameReferenceExpression>()
            .any { it.variable() in counters && !it.isPassedToAppWithin(check) }
    }
}

private fun KtExpression.partsRunEveryTime(): List<KtExpression> = collectDescendantsOfType(canGoInside = {
    it !is KtIfExpression && it !is KtWhenExpression && it !is KtLoopExpression && it !is KtLambdaExpression &&
        it !is KtCatchClause
})

context(_: KaSession)
private fun KtWhileExpressionBase.steppedVariable(step: KtExpression): PsiElement? = when (step) {
    is KtUnaryExpression -> step.baseExpression?.takeIf { step.operationToken in unarySteps }?.variable()
    is KtBinaryExpression -> step.left?.variable()?.takeIf { variable ->
        val value = step.right
        value != null && when (step.operationToken) {
            in stepAssignments -> isSameEveryRound(value)
            KtTokens.EQ -> isStepFrom(variable, value)
            else -> false
        }
    }
    else -> null
}

context(_: KaSession)
private fun KtWhileExpressionBase.isStepFrom(variable: PsiElement, value: KtExpression): Boolean =
    when (val sum = KtPsiUtil.deparenthesize(value)) {
        is KtBinaryExpression -> when (sum.operationToken) {
            KtTokens.PLUS -> isStep(variable, sum.left, sum.right) || isStep(variable, sum.right, sum.left)
            KtTokens.MINUS -> isStep(variable, sum.left, sum.right)
            else -> false
        }
        is KtQualifiedExpression -> {
            val call = sum.selectorExpression as? KtCallExpression
            call?.calleeExpression?.text in stepFunctions &&
                isStep(variable, sum.receiverExpression, call?.valueArguments?.firstOrNull()?.getArgumentExpression())
        }
        else -> false
    }

context(_: KaSession)
private fun KtWhileExpressionBase.isStep(variable: PsiElement, from: KtExpression?, amount: KtExpression?): Boolean =
    from != null && (from.variable() == variable || isStepFrom(variable, from)) &&
        (amount == null || isSameEveryRound(amount))

context(_: KaSession)
private fun KtWhileExpressionBase.isSameEveryRound(amount: KtExpression): Boolean =
    (valuesReadBy(listOf(amount)) + amount).none { it.collectDescendantsOfType<KtCallExpression>().isNotEmpty() }

context(session: KaSession)
private fun KtNameReferenceExpression.isPassedToAppWithin(check: KtExpression): Boolean = parents
    .takeWhile { it != check }
    .filter { it is KtValueArgument && it !is KtLambdaArgument }
    .mapNotNull { it.parent.parent as? KtCallExpression }
    .any { call -> with(session) { call.resolveSymbol() }?.callableId?.isLibrary() != true }

context(session: KaSession)
private fun KtExpression.advancesTestTime(): Boolean = this is KtBinaryExpression &&
    operationToken in stepAssignments &&
    with(session) { left?.expressionType?.isSubtypeOf(testTimeSource) } == true

context(_: KaSession)
private fun drains(everyRound: List<KtExpression>, checks: LoopChecks): Boolean {
    val drained = everyRound.mapNotNullTo(mutableSetOf()) { it.removalSource()?.variable() }
    return drained.isNotEmpty() && checks.expressions.any { check ->
        val taken = check.collectDescendantsOfType<KtCallExpression>().mapNotNull { it.removalSource() }
        check.collectDescendantsOfType<KtNameReferenceExpression>().any { it !in taken && it.variable() in drained }
    }
}

context(session: KaSession)
private fun KtExpression.removalSource(): KtExpression? {
    val removal = (this as? KtCallExpression)?.takeIf { it.calleeExpression?.text in removals }
    val isLibrary = with(session) { removal?.resolveSymbol() }?.callableId?.isLibrary() == true
    return removal?.takeIf { isLibrary }?.getQualifiedExpressionForSelector()?.receiverExpression
}
