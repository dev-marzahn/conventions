package dev.marzahn.conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDoWhileExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtWhileExpression
import org.jetbrains.kotlin.psi.KtWhileExpressionBase

internal val sleeps =
    setOf("java.lang.Thread.sleep", "java.util.concurrent.TimeUnit.sleep", "android.os.SystemClock.sleep")
internal val delays = setOf("kotlinx.coroutines.delay", "kotlinx.coroutines.time.delay")
private val nullingTimeouts = setOf("kotlinx.coroutines.withTimeoutOrNull", "kotlinx.coroutines.time.withTimeoutOrNull")
internal val timeouts =
    nullingTimeouts + setOf("kotlinx.coroutines.withTimeout", "kotlinx.coroutines.time.withTimeout")
internal val callerContextCalls = timeouts + setOf(
    "kotlinx.coroutines.withContext", "kotlinx.coroutines.coroutineScope", "kotlinx.coroutines.supervisorScope",
)

private val waitNames = (sleeps + delays + nullingTimeouts).mapTo(mutableSetOf()) { it.substringAfterLast('.') }
private val markChecks = setOf("hasPassedNow", "hasNotPassedNow")
private val timedNames = waitNames + markChecks + setOf("withTimeout", ".now")

class RealTimeWait(config: Config) :
    Rule(config, "Wait for the signal the test needs, or use virtual time: real time depends on the machine."),
    RequiresAnalysisApi {
    override fun visit(root: KtFile) {
        if (root.isTestSource() && (root.mayReadRealClock() || timedNames.any { it in root.text })) super.visit(root)
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        if (expression.mayCall(waitNames) && analyze(expression) { expression.waitsInRealTime() }) {
            report(Finding(Entity.from(expression), description))
        } else {
            super.visitCallExpression(expression)
        }
    }

    override fun visitWhileExpression(expression: KtWhileExpression) {
        if (!reportPolling(expression)) super.visitWhileExpression(expression)
    }

    override fun visitDoWhileExpression(expression: KtDoWhileExpression) {
        if (!reportPolling(expression)) super.visitDoWhileExpression(expression)
    }

    private fun reportPolling(loop: KtWhileExpressionBase): Boolean {
        val polls = analyze(loop) { loop.pollsOnRealDeadline() }
        if (polls) report(Finding(Entity.from(loop), description))
        return polls
    }
}

context(_: KaSession)
private fun KtCallExpression.waitsInRealTime(): Boolean = when (callableName()) {
    in sleeps -> true
    in delays -> coroutineClock() == CoroutineClock.REAL
    in nullingTimeouts -> coroutineClock() == CoroutineClock.REAL && expectsTimeout()
    else -> false
}
