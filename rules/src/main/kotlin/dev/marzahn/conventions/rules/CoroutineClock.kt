@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedFunctionSymbol
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.psi.psiUtil.getQualifiedExpressionForSelector
import org.jetbrains.kotlin.psi.psiUtil.parents

internal enum class CoroutineClock { REAL, VIRTUAL, UNKNOWN }

internal const val COROUTINES = "kotlinx.coroutines"
internal const val COROUTINE_TESTS = "$COROUTINES.test"
internal const val RUN_BLOCKING = "$COROUTINES.runBlocking"

private val scopeTypes = classIds(COROUTINES, "CoroutineScope")

internal fun KtExpression.enclosingCalls(): Sequence<KtCallExpression> = parents
    .takeWhile { it !is KtClassOrObject }
    .filterIsInstance<KtLambdaExpression>()
    .mapNotNull { it.enclosingCall() }

context(_: KaSession)
internal fun KtExpression.coroutineClock(): CoroutineClock =
    enclosingCalls().firstNotNullOfOrNull { it.blockClock() } ?: CoroutineClock.UNKNOWN

context(session: KaSession)
private fun KtCallExpression.blockClock(): CoroutineClock? {
    val callee = with(session) { resolveSymbol() } as? KaNamedFunctionSymbol ?: return CoroutineClock.UNKNOWN
    val packageName = callee.callableId?.packageName?.asString().orEmpty()
    return when {
        packageName == COROUTINE_TESTS -> CoroutineClock.VIRTUAL
        "$packageName.".startsWith("$COROUTINES.") -> builderClock()
        callee.isSuspend || callee.isInline -> null
        else -> CoroutineClock.UNKNOWN
    }
}

context(_: KaSession)
private fun KtCallExpression.builderClock(): CoroutineClock? {
    val arguments = valueArguments.mapNotNull { it.getArgumentExpression() }
    return arguments.firstNotNullOfOrNull { it.dispatcherClock() } ?: when {
        callableName() == RUN_BLOCKING -> CoroutineClock.REAL
        else -> receiverScopeClock(mayReplaceDispatcher = arguments.any { it.mayNameDispatcher() })
    }
}

context(_: KaSession)
private fun KtCallExpression.receiverScopeClock(mayReplaceDispatcher: Boolean): CoroutineClock? {
    val receiver = getQualifiedExpressionForSelector()?.receiverExpression
    return when {
        receiver == null || receiver is KtThisExpression || !receiver.isAny(scopeTypes) -> null
        mayReplaceDispatcher -> CoroutineClock.UNKNOWN
        else -> receiver.dispatcherClock() ?: CoroutineClock.UNKNOWN
    }
}
