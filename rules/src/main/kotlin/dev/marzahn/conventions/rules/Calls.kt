@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression

internal fun KtCallExpression.mayCall(names: Set<String>): Boolean {
    val name = (calleeExpression as? KtNameReferenceExpression)?.getReferencedName() ?: return false
    return name in names || containingKtFile.findImportByAlias(name)?.importedFqName?.shortName()?.asString() in names
}

context(session: KaSession)
internal fun KtCallExpression.callableName(): String? =
    with(session) { resolveSymbol() }?.callableId?.asSingleFqName()?.asString()
