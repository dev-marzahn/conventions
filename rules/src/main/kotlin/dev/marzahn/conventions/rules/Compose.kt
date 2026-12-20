@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaValueParameterSymbol
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtValueArgument

internal val composableAnnotation = ClassId.topLevel(FqName("androidx.compose.runtime.Composable"))

internal fun KtLambdaExpression.enclosingCall(): KtCallExpression? {
    val argument = parent as? KtValueArgument ?: return null
    return (argument.parent as? KtCallExpression) ?: (argument.parent?.parent as? KtCallExpression)
}

context(session: KaSession)
internal fun KtLambdaExpression.inlineParameter(): KaValueParameterSymbol? = with(session) {
    val resolved = enclosingCall()?.resolveCall() ?: return@with null
    val callee = resolved.signature.symbol as? KaNamedFunctionSymbol ?: return@with null
    val parameter = resolved.valueArgumentMapping[this@inlineParameter]?.symbol ?: return@with null
    if (callee.isInline && !parameter.isNoinline && !parameter.isCrossinline) parameter else null
}
