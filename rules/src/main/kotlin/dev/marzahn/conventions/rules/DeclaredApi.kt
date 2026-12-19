@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.annotations.KaAnnotated
import org.jetbrains.kotlin.analysis.api.resolution.KaCompoundVariableAccessCall
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaPropertySymbol
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtUnaryExpression

internal const val REQUIRES_API = "androidx.annotation.RequiresApi"
internal const val TARGET_API = "android.annotation.TargetApi"

internal val REQUIRING_ANNOTATIONS = setOf(REQUIRES_API)
internal val GUARDING_ANNOTATIONS = setOf(REQUIRES_API, TARGET_API)

internal enum class Access(val reads: Boolean, val writes: Boolean) {
    READ(reads = true, writes = false),
    WRITE(reads = false, writes = true),
    READ_WRITE(reads = true, writes = true),
    INITIALIZE(reads = false, writes = false),
}

internal fun KaSession.accessAt(element: KtElement): Access =
    if (element is KtNameReferenceExpression) access(element) else Access.READ

internal fun KaSession.access(reference: KtNameReferenceExpression): Access {
    val lhs = (reference.parent as? KtQualifiedExpression)?.takeIf { it.selectorExpression == reference } ?: reference
    val parent = lhs.parent
    return when {
        parent is KtBinaryExpression && parent.left == lhs && parent.operationToken == KtTokens.EQ -> Access.WRITE
        parent is KtBinaryExpression && parent.left == lhs &&
            parent.resolveCall() is KaCompoundVariableAccessCall -> Access.READ_WRITE
        parent is KtUnaryExpression && parent.resolveCall() is KaCompoundVariableAccessCall -> Access.READ_WRITE
        else -> Access.READ
    }
}

internal fun KaAnnotated.annotatedApi(annotations: Set<String>): Int? = this.annotations
    .filter { it.classId?.asFqNameString() in annotations }
    .flatMap { it.arguments }
    .mapNotNull { it.expression.intValue() }
    .maxOrNull()

internal fun KaSession.declaredApi(member: KaCallableSymbol, access: Access, annotations: Set<String>): Int? =
    (usedParts(member, access) + enclosingClasses(member)).mapNotNull { it.annotatedApi(annotations) }.maxOrNull()

internal fun memberApi(member: KaCallableSymbol, access: Access, annotations: Set<String>): Int? =
    usedParts(member, access).mapNotNull { it.annotatedApi(annotations) }.maxOrNull()

private fun usedParts(member: KaCallableSymbol, access: Access): List<KaAnnotated> = when (member) {
    is KaPropertySymbol -> listOfNotNull(
        member,
        member.backingFieldSymbol,
        member.getter?.takeIf { access.reads },
        member.setter?.takeIf { access.writes },
    )
    else -> listOf(member)
}

private fun KaSession.enclosingClasses(member: KaCallableSymbol): List<KaClassSymbol> =
    generateSequence(member.containingDeclaration) { it.containingDeclaration }
        .filterIsInstance<KaClassSymbol>()
        .toList()
