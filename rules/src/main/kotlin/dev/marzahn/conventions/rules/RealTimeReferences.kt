@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.psiUtil.getQualifiedExpressionForSelector

context(session: KaSession)
internal fun KtNameReferenceExpression.localRealTime(): RealTime? =
    when (val declaration = with(session) { resolveSymbol() }?.psi) {
        is KtProperty -> if (declaration.isLocal && !declaration.isVar) declaration.assignedRealTime() else null
        is KtDestructuringDeclarationEntry -> declaration.componentRealTime()
        is KtParameter -> declaration.scopeReceiver()?.realTime()
        is KtFunctionLiteral -> declaration.scopeReceiver()?.realTime()
        else -> null
    }

context(_: KaSession)
internal fun KtCallExpression.scopeResult(): RealTime? {
    if (callableName() !in resultScopeCalls) return null
    return (valueArguments.lastOrNull()?.getArgumentExpression() as? KtLambdaExpression)?.results()?.anyRealTime()
}

context(_: KaSession)
private fun KtProperty.assignedRealTime(): RealTime? {
    initializer?.let { return it.realTime() }
    return PsiTreeUtil.collectElementsOfType(parent, KtBinaryExpression::class.java)
        .filter { it.operationToken == KtTokens.EQ && it.left?.refersTo(this) == true }
        .mapNotNull { it.right }
        .anyRealTime()
}

context(session: KaSession)
private fun KtExpression.refersTo(property: KtProperty): Boolean = with(session) {
    this@refersTo is KtNameReferenceExpression && getReferencedName() == property.name &&
        resolveSymbol()?.psi == property
}

context(session: KaSession)
private fun KtDestructuringDeclarationEntry.componentRealTime(): RealTime? {
    val declaration = (parent as? KtDestructuringDeclaration)?.takeUnless { it.isVar }
    return declaration?.source()?.realTime()?.durationReadBy(with(session) { resolveSymbol() }?.callableId)
}

context(_: KaSession)
internal fun KtDestructuringDeclaration.source(): KtExpression? =
    initializer ?: (parent as? KtParameter)?.scopeReceiver()

context(_: KaSession)
internal fun KtParameter.scopeReceiver(): KtExpression? = (ownerDeclaration as? KtFunctionLiteral)?.scopeReceiver()

context(_: KaSession)
internal fun KtFunctionLiteral.scopeReceiver(): KtExpression? {
    val call = (parent as? KtLambdaExpression)?.enclosingCall()?.takeIf { it.callableName() in scopeCalls }
    return call?.getQualifiedExpressionForSelector()?.receiverExpression
}
