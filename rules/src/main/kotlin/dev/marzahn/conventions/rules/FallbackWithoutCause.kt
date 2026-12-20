@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import com.intellij.psi.util.PsiTreeUtil
import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.resolution.KaExplicitReceiverValue
import org.jetbrains.kotlin.analysis.api.resolution.KaImplicitReceiverValue
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.analysis.api.symbols.KaFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaReceiverParameterSymbol
import org.jetbrains.kotlin.analysis.api.types.KaFunctionType
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.name.StandardClassIds
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFunction
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtThisExpression

class FallbackWithoutCause(config: Config) :
    Rule(config, "Keep the exception a fallback replaces: log it, wrap it or pass it on."), RequiresAnalysisApi {
    private val fallbackFunctions: Set<String> by config(emptyList<String>()) { it.toSet() }
    private val callees by lazy { builtInCallees + fallbackFunctions.map { it.substringAfterLast('.') } }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (expression.mayCall(callees) && analyze(expression) { expression.dropsCause(fallbackFunctions) }) {
            report(Finding(Entity.from(expression), description))
        }
    }
}

private const val FLOW_CATCH = "kotlinx.coroutines.flow.catch"
private val resultFallbacks = setOf("kotlin.Result.getOrNull", "kotlin.getOrDefault", "kotlin.getOrElse")
private val emits = setOf("kotlinx.coroutines.flow.FlowCollector.emit", "kotlinx.coroutines.flow.emitAll")
private val emitCallees = emits.mapTo(mutableSetOf()) { it.substringAfterLast('.') }
private val builtInCallees = (resultFallbacks + FLOW_CATCH).mapTo(mutableSetOf()) { it.substringAfterLast('.') }

context(session: KaSession)
private fun KtCallExpression.dropsCause(fallbackFunctions: Set<String>): Boolean {
    val call = with(session) { resolveCall() } ?: return false
    val name = call.signature.symbol.callableId?.asSingleFqName()?.asString()
    val handler = call.valueArgumentMapping.entries
        .firstOrNull { (_, parameter) -> parameter.symbol.returnType.takesException() }
        ?.key?.let { KtPsiUtil.deparenthesize(it) ?: it }
    val fallback = when (name) {
        FLOW_CATCH -> handler?.inlineFunction()?.emitsToOwnCollector() == true
        in resultFallbacks -> followsRunCatching()
        else -> name in fallbackFunctions
    }
    return fallback && handler?.passesCause() != true
}

context(session: KaSession)
private fun KaType.takesException() = with(session) {
    val cause = (this@takesException as? KaFunctionType)?.parameterTypes?.firstOrNull()
    cause != null && cause.isSubtypeOf(StandardClassIds.Throwable)
}

context(_: KaSession)
private fun KtCallExpression.followsRunCatching(): Boolean {
    val qualified = (parent as? KtQualifiedExpression)?.takeIf { it.selectorExpression == this } ?: return false
    val receiver = KtPsiUtil.deparenthesize(qualified.receiverExpression)
    val origin = (receiver as? KtQualifiedExpression)?.selectorExpression ?: receiver
    return origin is KtCallExpression && origin.callableName() == "kotlin.runCatching"
}

private fun KtExpression.inlineFunction(): KtFunction? = when (this) {
    is KtLambdaExpression -> functionLiteral
    is KtNamedFunction -> this
    else -> null
}

context(session: KaSession)
private fun KtFunction.emitsToOwnCollector(): Boolean = with(session) {
    val owner = symbol as? KaFunctionSymbol ?: return@with false
    val collector = owner.receiverParameter ?: return@with false
    PsiTreeUtil.collectElementsOfType(bodyExpression, KtCallExpression::class.java)
        .any { it.mayCall(emitCallees) && it.emitsTo(collector, owner) }
}

context(session: KaSession)
private fun KtCallExpression.emitsTo(collector: KaReceiverParameterSymbol, owner: KaFunctionSymbol): Boolean =
    with(session) {
        val call = resolveCall() ?: return@with false
        if (call.signature.symbol.callableId?.asSingleFqName()?.asString() !in emits) return@with false
        when (val receiver = call.dispatchReceiver ?: call.extensionReceiver) {
            is KaImplicitReceiverValue -> receiver.symbol == collector || receiver.symbol == owner
            is KaExplicitReceiverValue -> receiver.expression.resolvesToCollector(collector, owner)
            else -> false
        }
    }

context(session: KaSession)
private fun KtExpression.resolvesToCollector(
    collector: KaReceiverParameterSymbol,
    owner: KaFunctionSymbol,
): Boolean = with(session) {
    val target = KtPsiUtil.deparenthesize(this@resolvesToCollector)
    if (target !is KtThisExpression) return@with false
    val symbol = target.instanceReference.resolveSymbol()
    symbol == collector || symbol == owner
}

context(_: KaSession)
private fun KtExpression.passesCause() = inlineFunction()?.usesCause() ?: true

context(session: KaSession)
private fun KtFunction.usesCause(): Boolean = with(session) {
    val cause = (symbol as? KaFunctionSymbol)?.valueParameters?.firstOrNull() ?: return@with false
    val name = cause.name.asString()
    PsiTreeUtil.collectElementsOfType(bodyExpression, KtNameReferenceExpression::class.java)
        .any { it.getReferencedName() == name && it.resolveSymbol() == cause }
}
