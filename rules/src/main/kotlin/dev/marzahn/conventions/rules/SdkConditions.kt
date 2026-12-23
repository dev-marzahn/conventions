package dev.marzahn.conventions.rules

import com.intellij.psi.tree.IElementType
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.annotations.KaAnnotation
import org.jetbrains.kotlin.analysis.api.annotations.KaAnnotationValue
import org.jetbrains.kotlin.analysis.api.resolution.KaFunctionCall
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaKotlinPropertySymbol
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtPrefixExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtReturnExpression

internal data class Bounds(val whenTrue: Int, val whenFalse: Int) {
    operator fun not() = Bounds(whenFalse, whenTrue)

    infix fun and(other: Bounds) =
        Bounds(maxOf(whenTrue, other.whenTrue), minOf(whenFalse, maxOf(whenTrue, other.whenFalse)))

    infix fun or(other: Bounds) = !(!this and !other)

    companion object {
        val UNKNOWN = Bounds(0, 0)
        val ASSUMED_GUARD = Bounds(Int.MAX_VALUE, Int.MAX_VALUE)
    }
}

internal class SdkConditions(private val session: KaSession, private val unchangedClasses: UnchangedClasses) {
    private val resolving = mutableSetOf<KtProperty>()

    fun of(expression: KtExpression?): Bounds = when (val bare = expression?.let(KtPsiUtil::safeDeparenthesize)) {
        is KtPrefixExpression -> if (bare.operationToken == KtTokens.EXCL) !of(bare.baseExpression) else Bounds.UNKNOWN
        is KtBinaryExpression -> binary(bare)
        null -> Bounds.UNKNOWN
        else -> predicate(bare)
    }

    private fun binary(expression: KtBinaryExpression): Bounds {
        val operator = expression.operationToken
        val compare = COMPARISONS[operator]
        return when {
            operator == KtTokens.ANDAND -> of(expression.left) and of(expression.right)
            operator == KtTokens.OROR -> of(expression.left) or of(expression.right)
            compare == null -> Bounds.UNKNOWN
            expression.left.isSdkInt() -> comparison(expression.right) { sdk, bound -> compare(sdk, bound) }
            expression.right.isSdkInt() -> comparison(expression.left) { sdk, bound -> compare(bound, sdk) }
            else -> Bounds.UNKNOWN
        }
    }

    private fun comparison(bound: KtExpression?, holds: (sdk: Int, bound: Int) -> Boolean): Bounds {
        val value = bound.constantInt() ?: return Bounds.UNKNOWN
        val levels = 0..value + 1
        return Bounds(
            whenTrue = levels.firstOrNull { holds(it, value) } ?: levels.last,
            whenFalse = levels.firstOrNull { !holds(it, value) } ?: levels.last,
        )
    }

    private fun predicate(expression: KtExpression): Bounds {
        val symbol = expression.callable() ?: return Bounds.UNKNOWN
        val check = symbol.annotations.firstOrNull { it.classId?.asFqNameString() == CHECKS_SDK_INT }
        return when {
            check != null -> Bounds(checkedLevel(check, symbol, expression) ?: 0, 0)
            symbol.isUnchangedVal() -> Bounds.ASSUMED_GUARD
            else -> propertyBounds(symbol.psi as? KtProperty)
        }
    }

    private fun KaCallableSymbol.isUnchangedVal(): Boolean =
        this is KaKotlinPropertySymbol && isVal && with(session) { unchangedClasses.declare(this@isUnchangedVal) }

    private fun checkedLevel(check: KaAnnotation, symbol: KaCallableSymbol, expression: KtExpression): Int? {
        val arguments = check.arguments.associate { it.name.asString() to it.expression.intValue() }
        val index = arguments["parameter"]?.takeIf { it >= 0 }
        return arguments["api"]?.takeIf { it > 0 }
            ?: index?.let { (symbol as? KaFunctionSymbol)?.valueParameters?.getOrNull(it) }
                ?.let { parameter -> argumentFor(expression, parameter).constantInt() }
    }

    @OptIn(KaExperimentalApi::class)
    private fun argumentFor(expression: KtExpression, parameter: KaCallableSymbol): KtExpression? = with(session) {
        val call = expression.callExpression()?.resolveCall() as? KaFunctionCall<*>
        call?.valueArgumentMapping?.entries?.firstOrNull { it.value.symbol == parameter }?.key
    }

    private fun propertyBounds(property: KtProperty?): Bounds {
        if (property == null || property.isVar || !resolving.add(property)) return Bounds.UNKNOWN
        val getter = property.getter
        val bounds = of(if (getter == null) property.initializer else getter.bodyExpression.returnedValue())
        resolving.remove(property)
        return bounds
    }

    private fun KtExpression?.constantInt(): Int? = this?.let { with(session) { it.evaluate()?.value as? Int } }

    private fun KtExpression?.isSdkInt() =
        this?.let(KtPsiUtil::safeDeparenthesize)?.callable()?.callableId?.asSingleFqName()?.asString() == SDK_INT

    @OptIn(KaExperimentalApi::class)
    private fun KtExpression.callable(): KaCallableSymbol? = when (this) {
        is KtQualifiedExpression -> selectorExpression?.callable()
        is KtCallExpression -> calleeExpression?.callable()
        is KtNameReferenceExpression -> with(session) { resolveSymbol() as? KaCallableSymbol }
        else -> null
    }

    private companion object {
        const val SDK_INT = "android.os.Build.VERSION.SDK_INT"
        const val CHECKS_SDK_INT = "androidx.annotation.ChecksSdkIntAtLeast"
        val COMPARISONS: Map<IElementType, (Int, Int) -> Boolean> = mapOf(
            KtTokens.GT to { a, b -> a > b },
            KtTokens.GTEQ to { a, b -> a >= b },
            KtTokens.LT to { a, b -> a < b },
            KtTokens.LTEQ to { a, b -> a <= b },
            KtTokens.EQEQ to { a, b -> a == b },
            KtTokens.EXCLEQ to { a, b -> a != b },
        )
    }
}

internal fun KaAnnotationValue.intValue() = (this as? KaAnnotationValue.ConstantValue)?.value?.value as? Int

private fun KtExpression.callExpression(): KtCallExpression? = when (this) {
    is KtCallExpression -> this
    is KtQualifiedExpression -> selectorExpression as? KtCallExpression
    else -> null
}

private fun KtExpression?.returnedValue(): KtExpression? = when (this) {
    is KtBlockExpression -> (statements.singleOrNull() as? KtReturnExpression)?.returnedExpression
    else -> this
}
