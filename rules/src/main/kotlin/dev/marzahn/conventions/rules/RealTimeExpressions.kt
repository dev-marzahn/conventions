@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtTryExpression
import org.jetbrains.kotlin.psi.KtUnaryExpression
import org.jetbrains.kotlin.psi.KtWhenExpression

private const val MINUS = "minus"
private const val CONTAINS = "contains"
private val arithmetic = setOf("plus", MINUS, "times", "div", "rem")
private val operators = arithmetic + setOf("compareTo", "equals", CONTAINS,"rangeTo", "rangeUntil")

private val timeTypes = setOf(
    "kotlin.time.Duration",
    "java.time.Duration",
    "kotlin.time.TimeMark",
    "kotlin.time.ComparableTimeMark",
    "$MONOTONIC_CLOCK.ValueTimeMark",
    "kotlin.ranges.ClosedRange",
    "kotlin.ranges.ClosedFloatingPointRange",
    "kotlin.ranges.OpenEndRange",
    "kotlin.ranges.IntRange",
    "kotlin.ranges.LongRange",
)

context(_: KaSession)
internal fun KtExpression.realTime(): RealTime? = when (val value = KtPsiUtil.deparenthesize(this)) {
    is KtNameReferenceExpression -> value.localRealTime()
    is KtCallExpression -> value.clockReading() ?: value.scopeResult()
    is KtQualifiedExpression -> value.memberRealTime()
    is KtBinaryExpression -> value.operationRealTime()
    is KtUnaryExpression -> value.baseExpression?.realTime()
    is KtIfExpression -> listOfNotNull(value.then, value.`else`).anyRealTime()
    is KtWhenExpression -> value.entries.mapNotNull { it.expression }.anyRealTime()
    is KtTryExpression -> (value.catchClauses.mapNotNull { it.catchBody } + value.tryBlock).anyRealTime()
    is KtBlockExpression -> value.statements.lastOrNull()?.realTime()
    else -> null
}

context(_: KaSession)
internal fun List<KtExpression>.anyRealTime(): RealTime? {
    val times = mapNotNull { it.realTime() }
    val time = times.find { it.clock == RealClock.ELAPSED } ?: times.firstOrNull()
    return time?.copy(readings = times.readings())
}

context(_: KaSession)
private fun KtQualifiedExpression.memberRealTime(): RealTime? {
    val call = selectorExpression as? KtCallExpression
    return call?.clockReading() ?: selectorId()?.let { throughMember(it, call) }
}

context(_: KaSession)
private fun KtQualifiedExpression.throughMember(member: CallableId, call: KtCallExpression?): RealTime? {
    val fqName = member.asSingleFqName().asString()
    val name = member.callableName.asString()
    return when {
        fqName in passThroughScopeCalls -> receiverExpression.realTime()
        fqName in resultScopeCalls -> call?.scopeResult()
        member.mayCombineTimes() && name in operators -> {
            val arguments = call?.valueArguments.orEmpty().mapNotNull { it.getArgumentExpression() }
            combined(name, listOf(receiverExpression) + arguments)
        }
        else -> receiverExpression.realTime()?.let { memberOf(it, member) }
    }
}

context(_: KaSession)
private fun KtQualifiedExpression.memberOf(receiver: RealTime, member: CallableId): RealTime? = when {
    receiver.clock == RealClock.TIMED_VALUE -> receiver.durationReadBy(member)
    member.callableName.asString() == "elapsedNow" -> receiver.copy(clock = RealClock.ELAPSED)
    member.isLibrary() && holdsTime() -> receiver
    else -> null
}

context(session: KaSession)
private fun KtQualifiedExpression.selectorId(): CallableId? = with(session) {
    when (val selector = selectorExpression) {
        is KtCallExpression -> selector.resolveSymbol()?.callableId
        is KtNameReferenceExpression -> (selector.resolveSymbol() as? KaCallableSymbol)?.callableId
        else -> null
    }
}

private fun CallableId.isLibrary() = packageName.pathSegments().firstOrNull()?.asString() in setOf("kotlin", "java")

private fun CallableId.mayCombineTimes() =
    if (callableName.asString() == CONTAINS) packageName.asString() == "kotlin.ranges" else isLibrary()

context(session: KaSession)
private fun KtBinaryExpression.operationRealTime(): RealTime? {
    val operands = listOfNotNull(left, right)
    if (operationToken == KtTokens.ELVIS) return operands.anyRealTime()
    val operator = (with(session) { operationReference.resolveSymbol() } as? KaCallableSymbol)?.callableId
    return if (operator?.mayCombineTimes() == false) null else combined(operator?.callableName?.asString(), operands)
}

context(_: KaSession)
private fun KtExpression.combined(operator: String?, operands: List<KtExpression>): RealTime? {
    if (!holdsTime()) return null
    val times = operands.mapNotNull { it.realTime() }
    val clocks = times.map { it.clock }
    val clock = when {
        operator == MINUS && clocks == listOf(RealClock.INSTANT, RealClock.INSTANT) ->
            RealClock.ELAPSED.takeIf { times.first().readings != times.last().readings }
        operator in arithmetic && RealClock.INSTANT in clocks -> RealClock.INSTANT
        else -> RealClock.ELAPSED.takeIf { it in clocks }
    }
    return clock?.let { RealTime(it, times.readings()) }
}

context(session: KaSession)
private fun KtExpression.holdsTime(): Boolean = with(session) {
    val type = expressionType as? KaClassType ?: return@with false
    type.isPrimitive || type.classId.asFqNameString() in timeTypes
}
