package dev.marzahn.conventions.rules

import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.psi.KtCallableDeclaration
import org.jetbrains.kotlin.psi.KtClassLikeDeclaration
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtConstructor
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtFunction
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty

internal class ExpectActualPair(val expect: KtDeclaration, val actual: KtDeclaration) {
    fun parametersWithDefaultOnlyInExpect(): List<KtParameter> {
        val actualFunctions = actual.withMembers().filterIsInstance<KtFunction>().groupBy { it.identity() }
        return expect.withMembers().filterIsInstance<KtFunction>().flatMap { expectFunction ->
            val actualFunction = actualFunctions.counterpartOf(expectFunction) ?: return@flatMap emptyList()
            expectFunction.valueParameters.zip(actualFunction.valueParameters)
                .filter { (expected, actual) -> expected.hasDefaultValue() && !actual.hasDefaultValue() }
                .map { (_, actual) -> actual }
        }
    }
}

internal fun List<KtFile>.expectActualPairs(): List<ExpectActualPair> {
    val declarations = flatMap { it.declarations }
    val expects = declarations.filter { it.hasModifier(KtTokens.EXPECT_KEYWORD) }
    if (expects.isEmpty()) return emptyList()
    val actuals = declarations.filter { it.hasModifier(KtTokens.ACTUAL_KEYWORD) }.groupBy { it.identity() }
    return expects.mapNotNull { expect -> actuals.counterpartOf(expect)?.let { ExpectActualPair(expect, it) } }
}

private fun <T : KtDeclaration> Map<DeclarationIdentity?, List<T>>.counterpartOf(expect: KtDeclaration): T? {
    val identity = expect.identity() ?: return null
    val candidates = this[identity].orEmpty()
    return candidates.singleOrNull() ?: candidates.firstOrNull { it.typesInSignature() == expect.typesInSignature() }
}

private enum class DeclarationKind { CLASS, CONSTRUCTOR, FUNCTION, PROPERTY }

private data class DeclarationIdentity(val kind: DeclarationKind, val name: FqName?, val parameterCount: Int)

private fun KtDeclaration.identity(): DeclarationIdentity? = when (this) {
    is KtClassLikeDeclaration -> identity(DeclarationKind.CLASS)
    is KtConstructor<*> ->
        DeclarationIdentity(DeclarationKind.CONSTRUCTOR, getContainingClassOrObject().fqName, valueParameters.size)
    is KtNamedFunction -> identity(DeclarationKind.FUNCTION, valueParameters.size)
    is KtProperty -> identity(DeclarationKind.PROPERTY)
    else -> null
}

private fun KtNamedDeclaration.identity(kind: DeclarationKind, parameterCount: Int = 0) =
    DeclarationIdentity(kind, fqName, parameterCount)

private fun KtDeclaration.typesInSignature(): List<String?> =
    if (this is KtCallableDeclaration) {
        listOf(receiverTypeReference?.text) + valueParameters.map { it.typeReference?.text }
    } else {
        emptyList()
    }

private fun KtDeclaration.withMembers(): List<KtDeclaration> {
    if (this !is KtClassOrObject) return listOf(this)
    return listOfNotNull(this, primaryConstructor) + declarations.flatMap { it.withMembers() }
}
