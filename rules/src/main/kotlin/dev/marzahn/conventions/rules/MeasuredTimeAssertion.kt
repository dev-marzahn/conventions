@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtLambdaExpression

class MeasuredTimeAssertion(config: Config) :
    Rule(config, "Assert what the code did, not how long it took on this machine."), RequiresAnalysisApi {
    override fun visit(root: KtFile) {
        if (root.isTestSource() && root.mayReadRealClock()) super.visit(root)
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (expression.valueArguments.isEmpty()) return
        if (analyze(expression) { expression.assertsMeasuredTime() }) {
            report(Finding(Entity.from(expression), description))
        }
    }
}

private val preconditions = setOf("assert", "check", "require")
private val fluentMessages = setOf(
    "as", "describedAs", "withFailMessage", "overridingErrorMessage", "withMessage", "assertWithMessage", "check",
    "fact", "simpleFact", "fail", "failWithActual", "failWithoutActual", "failWithMessage", "failure",
    "failWithActualExpectedAndMessage", "failureWithActualExpected",
)

private fun CallableId.isAssertion(): Boolean {
    val name = callableName.asString()
    return when (packageName.asString()) {
        "kotlin" -> name in preconditions
        "kotlin.test", "org.junit", "org.junit.jupiter.api" -> name.startsWith("assert")
        in fluentLibraries -> name !in fluentMessages
        else -> false
    }
}

context(session: KaSession)
private fun KtCallExpression.assertsMeasuredTime(): Boolean = with(session) {
    resolveSymbol()?.callableId?.isAssertion() == true &&
        valueArguments.mapNotNull { it.getArgumentExpression() }
            .flatMap { it.assertedValues() }
            .any { it.realTime()?.clock == RealClock.ELAPSED }
}

context(session: KaSession)
private fun KtExpression.assertedValues(): List<KtExpression> = with(session) {
    if (this@assertedValues !is KtLambdaExpression) return@with listOf(this@assertedValues)
    results().filter { it.expressionType?.isBooleanType == true }
}
