@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedFunctionSymbol
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtWhileExpressionBase
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

private val yields = setOf("kotlinx.coroutines.yield", "java.lang.Thread.yield", "java.lang.Thread.onSpinWait")
private val pauses = yields + sleeps + delays
private val receives = setOf("receive", "receiveCatching")
private val blockingPackages = setOf("java.util.concurrent", "java.util.concurrent.locks")
private val untimedWaits = setOf("await", "get", "join", "take", "acquire")
private val timedWaits = untimedWaits + setOf("awaitTermination", "poll", "tryAcquire", "tryLock")

context(_: KaSession)
internal fun KtWhileExpressionBase.pollsOnRealDeadline(): Boolean =
    checksIn(listOfNotNull(condition)).readRealClock() || pausesUntilRealDeadline()

context(_: KaSession)
private fun KtWhileExpressionBase.pausesUntilRealDeadline(): Boolean {
    if (callsOutsideNestedLoops().none { it.callableName() in pauses }) return false
    val checks = checksIn(exits())
    return checks.readRealClock() || isInRealTimeout() && !waitsForSignal(checks) && !advancesTowardsExit(checks)
}

private fun KtWhileExpressionBase.callsOutsideNestedLoops(): List<KtCallExpression> =
    collectDescendantsOfType(canGoInside = { it == this || it !is KtWhileExpressionBase })

context(_: KaSession)
private fun KtWhileExpressionBase.isInRealTimeout() =
    enclosingCalls().any { it.callableName() in timeouts && it.coroutineClock() == CoroutineClock.REAL }

context(session: KaSession)
private fun KtWhileExpressionBase.waitsForSignal(checks: LoopChecks): Boolean =
    collectDescendantsOfType<KtCallExpression>().any { call ->
        val callee = with(session) { call.resolveSymbol() } as? KaNamedFunctionSymbol
        val id = callee?.callableId
        id != null && (call.alwaysWaits(id) || callee.isSuspend && id.mayWaitForSignal() && !checks.contain(call))
    }

private fun KtCallExpression.alwaysWaits(callee: CallableId): Boolean {
    val name = callee.callableName.asString()
    return when (callee.packageName.asString()) {
        in blockingPackages ->
            if (valueArguments.isEmpty()) name in untimedWaits else valueArguments.size > 1 && name in timedWaits
        "kotlinx.coroutines.flow" -> name == "first" && valueArguments.isNotEmpty()
        "kotlinx.coroutines.channels" -> name in receives
        else -> callee.asSingleFqName().asString() == "java.lang.Thread.join"
    }
}

private fun CallableId.mayWaitForSignal() = asSingleFqName().asString() !in pauses + callerContextCalls

private fun LoopChecks.contain(call: KtCallExpression) =
    expressions.any { PsiTreeUtil.isAncestor(it, call, false) }
