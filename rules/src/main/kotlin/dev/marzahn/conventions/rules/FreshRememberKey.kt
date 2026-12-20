@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import com.intellij.psi.util.PsiTreeUtil
import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.analysis.api.symbols.KaClassKind
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaConstructorSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaLocalVariableSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedFunctionSymbol
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.analysis.api.types.KaFunctionType
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFunction
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectLiteralExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtReturnExpression

class FreshRememberKey(config: Config) :
    Rule(
        config,
        "Do not key remember or LaunchedEffect on a fresh object without structural equals.",
    ),
    RequiresAnalysisApi {
    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (expression.valueArguments.isEmpty() || !expression.mayCall(keyedCallNames)) return
        val badKeys = analyze(expression) { expression.freshKeys() }
        badKeys.forEach { key -> report(Finding(Entity.from(key), description)) }
    }
}

private val keyedCallNames = setOf("remember", "LaunchedEffect")
private val keyedCallFqNames = setOf(
    "androidx.compose.runtime.remember",
    "androidx.compose.runtime.LaunchedEffect",
)
private val keyParameterNames = setOf("key1", "key2", "key3", "keys")
private val passThroughScopeCalls = setOf("kotlin.apply", "kotlin.also", "kotlin.takeIf", "kotlin.takeUnless")
private val builderScopeCalls = setOf("kotlin.apply", "kotlin.also")
private val equalsName = Name.identifier("equals")

context(session: KaSession)
private fun KtCallExpression.freshKeys(): List<KtExpression> = with(session) {
    val call = resolveCall() ?: return@with emptyList()
    val fqName = call.signature.symbol.callableId?.asSingleFqName()?.asString() ?: return@with emptyList()
    if (fqName !in keyedCallFqNames) return@with emptyList()
    val scope = composableRoot() ?: return@with emptyList()
    call.valueArgumentMapping.entries
        .filter { (_, parameter) -> parameter.symbol.name.asString() in keyParameterNames }
        .map { it.key }
        .filter { key -> key.freshConstructedType(scope, mutableSetOf())?.lacksStructuralEquals() == true }
}

context(session: KaSession)
private fun KtCallExpression.composableRoot(): KtFunction? = with(session) {
    var root: KtFunction? = null
    var current = PsiTreeUtil.getParentOfType(this@composableRoot, KtFunction::class.java)
    while (current != null) {
        when {
            current.isComposableFunction() -> root = current
            current is KtFunctionLiteral && (current.parent as? KtLambdaExpression)?.inlineParameter() != null -> Unit
            else -> break
        }
        current = PsiTreeUtil.getParentOfType(current, KtFunction::class.java)
    }
    root
}

context(session: KaSession)
private fun KtFunction.isComposableFunction(): Boolean = with(session) {
    if (symbol.annotations.any { it.classId == composableAnnotation }) return@with true
    val lambda = (this@isComposableFunction as? KtFunctionLiteral)?.parent as? KtLambdaExpression
        ?: return@with false
    val parameterType = lambda.enclosingCall()?.resolveCall()?.valueArgumentMapping?.get(lambda)?.symbol?.returnType
    parameterType?.annotations?.any { it.classId == composableAnnotation } == true
}

context(session: KaSession)
private fun KtExpression.freshConstructedType(scope: KtFunction, visited: MutableSet<KtProperty>): KaType? =
    with(session) {
        val expr = KtPsiUtil.deparenthesize(this@freshConstructedType) ?: return@with null
        when (expr) {
            is KtObjectLiteralExpression -> expr.expressionType
            is KtCallExpression -> expr.freshCallResultType(receiver = null, scope, visited)
            is KtDotQualifiedExpression -> {
                val selector = expr.selectorExpression as? KtCallExpression ?: return@with null
                selector.freshCallResultType(expr.receiverExpression, scope, visited)
            }
            is KtNameReferenceExpression -> {
                val local = expr.resolveSymbol() as? KaLocalVariableSymbol ?: return@with null
                val declaration = local.psi as? KtProperty ?: return@with null
                if (!PsiTreeUtil.isAncestor(scope, declaration, false)) return@with null
                if (declaration.hasDelegate() || !visited.add(declaration)) return@with null
                declaration.initializer?.freshConstructedType(scope, visited)
            }
            else -> null
        }
    }

context(session: KaSession)
private fun KtCallExpression.freshCallResultType(
    receiver: KtExpression?,
    scope: KtFunction,
    visited: MutableSet<KtProperty>,
): KaType? = with(session) {
    val call = resolveCall() ?: return@with null
    val symbol = call.signature.symbol
    if (symbol is KaConstructorSymbol) return@with expressionType
    if (symbol.annotations.any { it.classId == composableAnnotation }) return@with null
    val fqName = symbol.callableId?.asSingleFqName()?.asString()
    if (fqName in passThroughScopeCalls) return@with receiver?.freshConstructedType(scope, visited)
    if (call.dispatchReceiver?.type is KaFunctionType && symbol.callableId?.callableName?.asString() == "invoke") {
        return@with expressionType
    }
    val target = symbol.psi as? KtNamedFunction ?: return@with null
    if (target.returnsConstructedValue()) expressionType else null
}

context(session: KaSession)
private fun KtNamedFunction.returnsConstructedValue(): Boolean = with(session) {
    val body = bodyExpression ?: return@with false
    if (body !is KtBlockExpression) return@with body.isDirectConstruction(body)
    PsiTreeUtil.collectElementsOfType(body, KtReturnExpression::class.java)
        .filter { PsiTreeUtil.getParentOfType(it, KtFunction::class.java) == this@returnsConstructedValue }
        .any { it.returnedExpression?.isDirectConstruction(body) == true }
}

context(session: KaSession)
private fun KtExpression.isDirectConstruction(body: KtExpression): Boolean = with(session) {
    val expr = KtPsiUtil.deparenthesize(this@isDirectConstruction) ?: return@with false
    when (expr) {
        is KtObjectLiteralExpression -> true
        is KtCallExpression -> expr.resolveCall()?.signature?.symbol is KaConstructorSymbol
        is KtDotQualifiedExpression -> expr.isQualifiedConstruction(body)
        is KtNameReferenceExpression -> expr.isLocalConstruction(body)
        else -> false
    }
}

context(session: KaSession)
private fun KtDotQualifiedExpression.isQualifiedConstruction(body: KtExpression): Boolean = with(session) {
    val selector = selectorExpression as? KtCallExpression ?: return@with false
    val call = selector.resolveCall() ?: return@with false
    val symbol = call.signature.symbol
    symbol is KaConstructorSymbol ||
        (symbol.callableId?.asSingleFqName()?.asString() in builderScopeCalls &&
            receiverExpression.isDirectConstruction(body))
}

context(session: KaSession)
private fun KtNameReferenceExpression.isLocalConstruction(body: KtExpression): Boolean = with(session) {
    val local = resolveSymbol() as? KaLocalVariableSymbol ?: return@with false
    val declaration = local.psi as? KtProperty ?: return@with false
    !declaration.hasDelegate() &&
        PsiTreeUtil.isAncestor(body, declaration, false) &&
        declaration.initializer?.isDirectConstruction(body) == true
}

context(session: KaSession)
private fun KaType.lacksStructuralEquals(): Boolean = with(session) {
    if (isPrimitive || isStringType || isUnitType) return@with false
    if (isNothingType) return@with false
    val symbol = (this@lacksStructuralEquals as? KaClassType)?.expandedSymbol ?: return@with false
    if (symbol.classKind !in constructibleClassKinds) return@with false
    if (symbol is KaNamedClassSymbol && (symbol.isData || symbol.isInline)) return@with false
    !symbol.overridesEquals()
}

private val constructibleClassKinds = setOf(KaClassKind.CLASS, KaClassKind.ANONYMOUS_OBJECT)

context(session: KaSession)
private fun KaClassSymbol.overridesEquals(): Boolean = with(session) {
    memberScope.callables(equalsName)
        .filterIsInstance<KaNamedFunctionSymbol>()
        .any { fn ->
            val paramType = fn.valueParameters.singleOrNull()?.returnType as? KaClassType
            paramType?.classId == StandardClassIds.Any &&
                fn.returnType.isBooleanType &&
                (fn.containingDeclaration as? KaClassSymbol)?.classId != StandardClassIds.Any
        }
}
