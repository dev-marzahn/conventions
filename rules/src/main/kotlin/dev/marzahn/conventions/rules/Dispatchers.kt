@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtQualifiedExpression

private val realDispatchers = setOf(
    "$COROUTINES.Dispatchers.Default",
    "$COROUTINES.Dispatchers.IO",
    "$COROUTINES.IO",
    "$COROUTINES.Dispatchers.Unconfined",
    "$COROUTINES.asCoroutineDispatcher",
)
private val realTimeTypes = classIds(COROUTINES, "ExecutorCoroutineDispatcher", "GlobalScope")
private val virtualTimeTypes = classIds(COROUTINE_TESTS, "TestDispatcher", "TestCoroutineScheduler", "TestScope")
private val contextTypes = classIds("kotlin.coroutines", "CoroutineContext")
private val dispatcherlessTypes = classIds(COROUTINES, "Job", "CoroutineName", "CoroutineExceptionHandler") +
    classIds("kotlin.coroutines", "EmptyCoroutineContext")

internal fun classIds(packageName: String, vararg names: String) =
    names.map { ClassId.topLevel(FqName("$packageName.$it")) }

context(session: KaSession)
internal fun KtExpression.isAny(types: List<ClassId>): Boolean = with(session) {
    val type = expressionType ?: return@with false
    types.any { type.isSubtypeOf(it) }
}

context(_: KaSession)
internal fun KtExpression.dispatcherClock(): CoroutineClock? {
    val value = KtPsiUtil.deparenthesize(this)
    return when {
        value == null || value is KtLambdaExpression -> null
        value.isAny(virtualTimeTypes) -> CoroutineClock.VIRTUAL
        value.isAny(realTimeTypes) -> CoroutineClock.REAL
        value is KtQualifiedExpression ->
            value.selectorExpression?.dispatcherClock() ?: value.receiverExpression.dispatcherClock()
        value is KtBinaryExpression -> value.right?.dispatcherClock() ?: value.left?.dispatcherClock()
        value is KtNameReferenceExpression -> value.namedDispatcherClock()
        value is KtCallExpression -> value.calledDispatcherClock()
        else -> null
    }
}

context(_: KaSession)
internal fun KtExpression.mayNameDispatcher(): Boolean = isAny(contextTypes) && !lacksDispatcher()

context(session: KaSession)
private fun KtNameReferenceExpression.namedDispatcherClock(): CoroutineClock? {
    val symbol = with(session) { resolveSymbol() } as? KaCallableSymbol
    val isReal = symbol?.callableId?.asSingleFqName()?.asString() in realDispatchers
    return if (isReal) CoroutineClock.REAL else valInitializer()?.dispatcherClock()
}

context(_: KaSession)
private fun KtNameReferenceExpression.valInitializer(): KtExpression? =
    (variable() as? KtProperty)?.takeUnless { it.isVar }?.initializer

context(_: KaSession)
private fun KtCallExpression.calledDispatcherClock(): CoroutineClock? = when (callableName()) {
    in realDispatchers -> CoroutineClock.REAL
    "$COROUTINES.CoroutineScope" -> valueArguments.singleOrNull()?.getArgumentExpression()?.let { context ->
        context.dispatcherClock() ?: CoroutineClock.REAL.takeIf { context.lacksDispatcher() }
    }
    else -> null
}

context(_: KaSession)
private fun KtExpression.lacksDispatcher(): Boolean {
    val context = KtPsiUtil.deparenthesize(this)
    return when {
        context == null -> false
        context.isAny(dispatcherlessTypes) -> true
        context is KtBinaryExpression -> listOf(context.left, context.right).all { it?.lacksDispatcher() == true }
        context is KtNameReferenceExpression -> context.valInitializer()?.lacksDispatcher() == true
        else -> false
    }
}
