package dev.marzahn.conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.analysis.api.symbols.KaKotlinPropertySymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedClassSymbol
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtPrefixExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPsiUtil

class RestatedDesignValue(config: Config) :
    Rule(config, "Assert behaviour instead of repeating a design value in a test."), RequiresAnalysisApi {
    override fun visit(root: KtFile) {
        if (root.isTestSource()) super.visit(root)
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (expression.valueArguments.isEmpty() || !expression.mayBeEquality()) return
        val comparison = analyze(expression) { expression.equality()?.takeIf { it.restatesDesign() } } ?: return
        report(Finding(Entity.from(comparison.expected), description))
    }
}

private val testSource = Regex("""test(?:[A-Z]\w*)?|\w*Test|androidTest[A-Z]\w*""")
private val sourceRoot = Regex("""/src/([^/]+)/(?:kotlin|java)/""")

private fun KtFile.isTestSource(): Boolean {
    val sourceSet = sourceRoot.findAll(virtualFilePath).lastOrNull()?.groupValues?.get(1)
        ?: virtualFilePath.substringAfterLast("/src/", "").substringBefore('/')
    return testSource.matches(sourceSet)
}

context(_: KaSession)
private fun Equality.restatesDesign(): Boolean {
    val value = KtPsiUtil.deparenthesize(expected) ?: expected
    val literal = if (value is KtPrefixExpression && value.operationToken == KtTokens.MINUS) {
        KtPsiUtil.deparenthesize(value.baseExpression)
    } else value
    if (literal is KtDotQualifiedExpression && literal.receiverExpression.isNumber()) {
        val unit = (literal.selectorExpression as? KtNameReferenceExpression)?.getReferencedName()
        return unit in dimensions || (unit in durations && actual.isMotionTime())
    }
    return when (val selector = (value as? KtDotQualifiedExpression)?.selectorExpression ?: value) {
        is KtCallExpression -> selector.isLiteralColor()
        is KtNameReferenceExpression -> selector.isProductionToken(actual)
        else -> value.isNumber() && actual.isMotionTime()
    }
}

private val dimensions = setOf("dp", "sp", "em", "px")
private val durations = setOf("milliseconds", "seconds", "microseconds", "nanoseconds", "minutes")
private val motion = setOf(
    "animation", "animate", "animated", "transition", "layout", "tween", "fade", "spring", "motion",
)
private val timeUnits = setOf("ms", "millis", "milliseconds", "duration", "seconds", "nanos")
private val wordBoundary = Regex("_+|(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])")
private fun String.words() = split(wordBoundary).map { it.lowercase() }

private fun KtExpression.referenceName(): String? = when (this) {
    is KtNameReferenceExpression -> getReferencedName()
    is KtCallExpression -> calleeExpression?.referenceName()
    is KtDotQualifiedExpression -> selectorExpression?.referenceName()
    else -> null
}

context(session: KaSession)
private fun KtExpression.isMotionTime(): Boolean {
    val value = KtPsiUtil.deparenthesize(this) ?: this
    val name = value.referenceName()?.words() ?: return false
    val receiver = (value as? KtDotQualifiedExpression)?.receiverExpression
    fun KtExpression.typeName() =
        (with(session) { expressionType } as? KaClassType)?.classId?.shortClassName?.asString()
    val timing = when (value.typeName()) {
        "Duration" -> true
        "Int", "Long", "Float", "Double" -> name.last() in timeUnits
        else -> false
    }
    return timing && (name.any { it in motion } || receiver?.referenceName()?.words()?.any { it in motion } == true ||
        receiver?.typeName()?.words()?.any { it in motion } == true)
}

private const val RGB = 3
private const val RGBA = 4

private fun KtExpression.isNumber(): Boolean = when (val value = KtPsiUtil.deparenthesize(this)) {
    is KtConstantExpression -> value.node.elementType in setOf(KtNodeTypes.INTEGER_CONSTANT, KtNodeTypes.FLOAT_CONSTANT)
    is KtPrefixExpression -> value.operationToken == KtTokens.MINUS && value.baseExpression?.isNumber() == true
    else -> false
}

private fun KtCallExpression.isLiteralColor(): Boolean {
    if (calleeExpression?.text != "Color") return false
    val channels = valueArguments.map { it.getArgumentExpression() }
    return when (channels.size) {
        1 -> channels.single()?.let { it.isNumber() && it.text.startsWith("0x", ignoreCase = true) } == true
        RGB, RGBA -> channels.all { it?.isNumber() == true }
        else -> false
    }
}

private val packedColor = Regex("0[xX](?:[a-fA-F0-9]_*){6}(?:(?:[a-fA-F0-9]_*){2})?[uU]?L?")
private val colorNames = setOf("palette", "color", "colors", "colour", "colours", "argb", "rgb")

private fun KaKotlinPropertySymbol.isNumericDesignToken(owner: KaNamedClassSymbol?): Boolean {
    val words = name.asString().words()
    if (words.last() == "px") return true
    val initializer = (psi as? KtProperty)?.initializer?.text.orEmpty()
    val context = words + owner?.name?.asString()?.words().orEmpty()
    return packedColor.matches(initializer) && context.any { it in colorNames }
}

@OptIn(KaExperimentalApi::class)
context(session: KaSession)
private fun KtNameReferenceExpression.isProductionToken(actual: KtExpression) = with(session) {
    val property = resolveSymbol() as? KaKotlinPropertySymbol ?: return@with false
    if (!property.isVal || property.getter?.isNotDefault == true) return@with false
    val owner = property.containingDeclaration as? KaNamedClassSymbol
    if (owner != null && !owner.classKind.isObject) return@with false
    if ((property.psi?.containingFile as? KtFile)?.isTestSource() == true) return@with false
    when ((property.returnType as? KaClassType)?.classId?.shortClassName?.asString()) {
        "Dp", "TextUnit", "Color", "Px" -> true
        "Duration" -> actual.isMotionTime()
        "Int", "Long", "UInt", "ULong" -> property.isNumericDesignToken(owner) || actual.isMotionTime()
        else -> false
    }
}
