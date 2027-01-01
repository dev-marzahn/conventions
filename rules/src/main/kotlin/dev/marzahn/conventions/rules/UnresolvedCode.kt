@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.diagnostics.KaDiagnosticCheckerKind
import org.jetbrains.kotlin.analysis.api.diagnostics.KaSeverity
import org.jetbrains.kotlin.analysis.api.diagnostics.diagnostics
import org.jetbrains.kotlin.analysis.api.projectStructure.KaSourceModule
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.analysis.api.session.useSiteModule
import org.jetbrains.kotlin.psi.KtFile

class UnresolvedCode(config: Config) :
    Rule(config, "Code that detekt can't resolve hides findings of the rules that need types."), RequiresAnalysisApi {
    override fun visitKtFile(file: KtFile) {
        super.visitKtFile(file)
        val errorsWithSidesMixed = analyze(file) { file.compilerErrors() }
        if (errorsWithSidesMixed.isEmpty()) return
        val separateSides = (analyze(file) { useSiteModule } as? KaSourceModule)?.separateExpectsAndActuals()
        val errors = separateSides?.compilerErrors(file) ?: errorsWithSidesMixed
        errors.forEach { report(it.findingIn(file)) }
    }
}

internal data class CompilerError(val name: String, val message: String, val offset: Int)

context(_: KaSession)
internal fun KtFile.compilerErrors(): List<CompilerError> =
    diagnostics().withCheckers(KaDiagnosticCheckerKind.COMMON)
        .filter { it.severity == KaSeverity.ERROR && it.factoryName !in errorsInCodeDetektResolves }
        .map { CompilerError(it.factoryName, it.defaultMessage, it.textRanges.first().startOffset) }
        .toList()

private val errorsUntilDetektSeparatesSourceSets =
    setOf("EXPECT_AND_ACTUAL_IN_THE_SAME_MODULE", "ACTUAL_WITHOUT_EXPECT")

private val errorsInCodeDetektResolves = errorsUntilDetektSeparatesSourceSets + "PRE_RELEASE_CLASS"

private fun CompilerError.findingIn(file: KtFile): Finding =
    Finding(Entity.from(file.findElementAt(offset) ?: file), "detekt can't resolve this code: $name: $message")
