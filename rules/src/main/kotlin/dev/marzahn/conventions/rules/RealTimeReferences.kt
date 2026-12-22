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
import org.jetbrains.kotlin.psi.KtQualifiedExpression

context(session: KaSession)
internal fun KtNameReferenceExpression.localRealTime(): RealTime? =
    when (val declaration = with(session) { resolveSymbol() }?.psi) {
        is KtProperty -> if (declaration.isLocal && !declaration.isVar) declaration.assignedRealTime() else null
        is KtDestructuringDeclarationEntry -> declaration.componentRealTime()
        is KtParameter -> declaration.scopedRealTime()
        is KtFunctionLiteral -> declaration.scopedRealTime()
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
    return declaration?.sourceRealTime()?.durationReadBy(with(session) { resolveSymbol() }?.callableId)
}

context(_: KaSession)
private fun KtDestructuringDeclaration.sourceRealTime(): RealTime? =
    initializer?.realTime() ?: (parent as? KtParameter)?.scopedRealTime()

context(_: KaSession)
private fun KtParameter.scopedRealTime(): RealTime? = (ownerDeclaration as? KtFunctionLiteral)?.scopedRealTime()

context(_: KaSession)
private fun KtFunctionLiteral.scopedRealTime(): RealTime? {
    val call = (parent as? KtLambdaExpression)?.enclosingCall()?.takeIf { it.callableName() in scopeCalls }
    return (call?.parent as? KtQualifiedExpression)?.receiverExpression?.realTime()
}
