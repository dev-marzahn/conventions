package dev.marzahn.conventions.rules

import com.intellij.psi.PsiElement
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtContainerNode
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtLoopExpression
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtWhenConditionWithExpression
import org.jetbrains.kotlin.psi.KtWhenEntry
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import org.jetbrains.kotlin.psi.psiUtil.parentsWithSelf

context(_: KaSession)
internal fun TimedOutValue.isExpectedByControl(position: PsiElement, use: PsiElement): Boolean {
    val control = if (position is KtContainerNode) position.parent else position
    return when {
        control is KtLoopExpression -> control.body == use
        control is KtIfExpression && control.condition == use -> isExpectedByCondition(control)
        control is KtWhenExpression && control.subjectExpression == use -> isExpectedByCases(control)
        control is KtWhenConditionWithExpression -> isExpectedByCase(control)
        else -> (control is KtIfExpression || control is KtWhenExpression) && isExpectedAt(control)
    }
}

context(_: KaSession)
private fun TimedOutValue.isExpectedByCondition(choice: KtIfExpression): Boolean = when {
    value != Expectation.TRUE -> choice.then?.fails() == true
    choice.`else` != null -> choice.`else`?.fails() == true
    else -> choice.then?.returns() == true && choice.isFollowedByFailure()
}

context(_: KaSession)
private fun TimedOutValue.isExpectedByCases(choice: KtWhenExpression): Boolean {
    val onTimeout = choice.entries.find { entry ->
        entry.conditions.any { (it as? KtWhenConditionWithExpression)?.expression?.constantExpectation() == value }
    }
    return onTimeout != null && choice.failsBeside(onTimeout)
}

context(_: KaSession)
private fun TimedOutValue.isExpectedByCase(condition: KtWhenConditionWithExpression): Boolean {
    val case = condition.parent as KtWhenEntry
    val choice = case.parent as KtWhenExpression
    return choice.subjectExpression == null &&
        if (value == Expectation.TRUE) choice.failsBeside(case) else case.expression?.fails() == true
}

context(_: KaSession)
private fun KtWhenExpression.failsBeside(case: KtWhenEntry): Boolean {
    val others = entries - case
    return others.isNotEmpty() && others.all { it.expression?.fails() == true }
}

internal fun KtExpression.returns(): Boolean = when (val end = KtPsiUtil.deparenthesize(this)) {
    is KtReturnExpression -> true
    is KtBlockExpression -> end.statements.lastOrNull()?.returns() == true
    else -> false
}

context(_: KaSession)
internal fun KtExpression.isFollowedByFailure(): Boolean {
    val block = getStrictParentOfType<KtBlockExpression>() ?: return false
    val end = block.statements.last()
    return end !in parentsWithSelf && end.fails()
}
