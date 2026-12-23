package dev.marzahn.conventions.rules

import com.intellij.psi.PsiElement
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPropertyAccessor
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtThrowExpression
import org.jetbrains.kotlin.psi.KtWhenConditionWithExpression
import org.jetbrains.kotlin.psi.KtWhenEntry
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.psiUtil.isAncestor
import org.jetbrains.kotlin.psi.psiUtil.parents

internal class VersionGuards(
    private val session: KaSession,
    private val target: PsiElement,
    unchangedClasses: UnchangedClasses,
) {
    private val conditions = SdkConditions(session, unchangedClasses)

    fun level(): Int = target.parents.maxOfOrNull(::guarantee) ?: 0

    private fun PsiElement?.holdsTarget() = this?.isAncestor(target, strict = false) == true

    private fun guarantee(parent: PsiElement): Int = when (parent) {
        is KtIfExpression -> ifBranch(parent)
        is KtWhenExpression -> whenBranch(parent)
        is KtBlockExpression -> parent.statements.takeWhile { !it.holdsTarget() }
            .filterIsInstance<KtIfExpression>().filter { it.then.exits() }
            .maxOfOrNull { conditions.of(it.condition).whenFalse } ?: 0
        is KtBinaryExpression -> shortCircuit(parent)
        is KtDeclaration -> requiredApi(parent)
        else -> 0
    }

    private fun ifBranch(expression: KtIfExpression): Int = when {
        expression.then.holdsTarget() -> conditions.of(expression.condition).whenTrue
        expression.`else`.holdsTarget() -> conditions.of(expression.condition).whenFalse
        else -> 0
    }

    private fun shortCircuit(expression: KtBinaryExpression): Int = when {
        !expression.right.holdsTarget() -> 0
        expression.operationToken == KtTokens.ANDAND -> conditions.of(expression.left).whenTrue
        expression.operationToken == KtTokens.OROR -> conditions.of(expression.left).whenFalse
        else -> 0
    }

    private fun whenBranch(expression: KtWhenExpression): Int {
        val index = expression.entries.indexOfFirst { it.holdsTarget() }
        if (expression.subjectExpression != null || index < 0) return 0
        val entry = expression.entries[index]
        val earlierFalse = expression.entries.take(index).maxOfOrNull { entryCondition(it).whenFalse } ?: 0
        val inBody = entry.expression.holdsTarget() && !entry.isElse
        return maxOf(earlierFalse, if (inBody) entryCondition(entry).whenTrue else 0)
    }

    private fun entryCondition(entry: KtWhenEntry): Bounds = entry.conditions
        .map { (it as? KtWhenConditionWithExpression)?.expression.let(conditions::of) }
        .reduceOrNull(Bounds::or) ?: Bounds.UNKNOWN

    private fun requiredApi(declaration: KtDeclaration): Int = with(session) {
        when (declaration) {
            is KtPropertyAccessor -> memberApi(declaration.property.symbol, declaration.access, GUARDING_ANNOTATIONS)
            is KtProperty -> memberApi(declaration.symbol, Access.INITIALIZE, GUARDING_ANNOTATIONS)
            else -> declaration.takeIf { it.annotationEntries.isNotEmpty() }?.symbol?.annotatedApi(GUARDING_ANNOTATIONS)
        } ?: 0
    }
}

private val KtPropertyAccessor.access get() = if (isGetter) Access.READ else Access.WRITE

private fun KtExpression?.exits() = when (this) {
    is KtReturnExpression, is KtThrowExpression -> true
    is KtBlockExpression -> statements.lastOrNull().let { it is KtReturnExpression || it is KtThrowExpression }
    else -> false
}
