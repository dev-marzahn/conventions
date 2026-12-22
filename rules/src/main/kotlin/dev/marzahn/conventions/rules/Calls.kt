@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtReturnExpression

internal val passThroughScopeCalls = setOf("kotlin.apply", "kotlin.also", "kotlin.takeIf", "kotlin.takeUnless")
internal val resultScopeCalls = setOf("kotlin.let", "kotlin.run", "kotlin.with")
internal val scopeCalls = passThroughScopeCalls + resultScopeCalls

internal fun KtCallExpression.mayCall(names: Set<String>): Boolean {
    val name = (calleeExpression as? KtNameReferenceExpression)?.getReferencedName() ?: return false
    return name in names || containingKtFile.findImportByAlias(name)?.importedFqName?.shortName()?.asString() in names
}

context(session: KaSession)
internal fun KtCallExpression.callableName(): String? =
    with(session) { resolveSymbol() }?.callableId?.asSingleFqName()?.asString()

context(session: KaSession)
internal fun KtLambdaExpression.results(): List<KtExpression> = with(session) {
    val returned = PsiTreeUtil.collectElementsOfType(functionLiteral, KtReturnExpression::class.java)
        .filter { it.resolveSymbol()?.psi == functionLiteral }
        .mapNotNull { it.returnedExpression }
    returned + listOfNotNull(bodyExpression?.statements?.lastOrNull())
}
