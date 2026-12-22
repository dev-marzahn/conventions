@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile

internal enum class RealClock { INSTANT, ELAPSED, TIMED_VALUE }

internal data class RealTime(val clock: RealClock, val readings: Set<KtCallExpression>)

internal const val MONOTONIC_CLOCK = "kotlin.time.TimeSource.Monotonic"
internal const val MONOTONIC_MARK = "$MONOTONIC_CLOCK.ValueTimeMark"

private val clockCalls = mapOf(
    "java.lang.System.nanoTime" to RealClock.INSTANT,
    "java.lang.System.currentTimeMillis" to RealClock.INSTANT,
    "android.os.SystemClock.elapsedRealtime" to RealClock.INSTANT,
    "android.os.SystemClock.elapsedRealtimeNanos" to RealClock.INSTANT,
    "android.os.SystemClock.uptimeMillis" to RealClock.INSTANT,
    "android.os.SystemClock.uptimeNanos" to RealClock.INSTANT,
    "android.os.SystemClock.currentThreadTimeMillis" to RealClock.INSTANT,
    "$MONOTONIC_CLOCK.markNow" to RealClock.INSTANT,
    "$MONOTONIC_MARK.elapsedNow" to RealClock.ELAPSED,
    "kotlin.time.measureTime" to RealClock.ELAPSED,
    "kotlin.system.measureNanoTime" to RealClock.ELAPSED,
    "kotlin.system.measureTimeMillis" to RealClock.ELAPSED,
    "kotlin.time.measureTimedValue" to RealClock.TIMED_VALUE,
)
private val clockCallNames = clockCalls.keys.map { it.substringAfterLast('.') }
private val timedValueDurations = setOf("duration", "component2")
private val wallClockCalls = setOf("kotlin.time.Clock.System.now", "kotlinx.datetime.Clock.System.now") +
    setOf("Instant", "LocalDateTime", "LocalTime", "OffsetDateTime", "ZonedDateTime").map { "java.time.$it.now" }
private val timePackages = setOf("kotlin.time", "kotlinx.datetime", "java.time")

internal fun KtFile.mayReadRealClock(): Boolean = clockCallNames.any { it in text }

context(session: KaSession)
internal fun KtCallExpression.clockReading(): RealTime? = with(session) {
    val call = resolveCall() ?: return@with null
    val source = call.extensionReceiver?.type as? KaClassType
    if (source != null && source.classId.asFqNameString() != MONOTONIC_CLOCK) return@with null
    clockCalls[callableName()]?.let { RealTime(it, setOf(this@clockReading)) }
}

context(session: KaSession)
internal fun KtExpression.readsRealClock(): Boolean = with(session) {
    PsiTreeUtil.collectElementsOfType(this@readsRealClock, KtExpression::class.java).any { part ->
        part.realTime() != null || part is KtCallExpression && part.readsWallClock() ||
            (part.expressionType as? KaClassType)?.classId?.asFqNameString() == MONOTONIC_MARK
    }
}

context(_: KaSession)
private fun KtCallExpression.readsWallClock() = valueArguments.isEmpty() && callableName() in wallClockCalls

context(session: KaSession)
internal fun KtExpression.holdsNumberOrTime(): Boolean = with(session) {
    val type = expressionType as? KaClassType ?: return@with false
    type.isPrimitive || type.classId.packageFqName.asString() in timePackages
}

internal fun RealTime.durationReadBy(member: CallableId?): RealTime? {
    val readsDuration = clock == RealClock.TIMED_VALUE && member?.callableName?.asString() in timedValueDurations
    return if (readsDuration) copy(clock = RealClock.ELAPSED) else null
}

internal fun List<RealTime>.readings(): Set<KtCallExpression> = flatMapTo(mutableSetOf()) { it.readings }
