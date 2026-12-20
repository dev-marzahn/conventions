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
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaPropertySymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaVariableSymbol
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtUnaryExpression

class StateWrittenDuringLayout(config: Config) :
    Rule(config, "Do not write Compose state during layout, measure or placement."), RequiresAnalysisApi {
    private var inLayout = false

    override fun visit(root: KtFile) {
        if (root.usesComposeUi()) super.visit(root)
    }

    override fun visitNamedFunction(function: KtNamedFunction) {
        val previous = inLayout
        inLayout = function.receiverTypeReference != null && analyze(function) { function.hasLayoutReceiver() }
        try {
            super.visitNamedFunction(function)
        } finally {
            inLayout = previous
        }
    }

    override fun visitLambdaExpression(lambdaExpression: KtLambdaExpression) {
        val previous = inLayout
        inLayout = (previous || lambdaExpression.enclosingCall() != null) &&
            analyze(lambdaExpression) { lambdaExpression.entersLayout(previous) }
        try {
            super.visitLambdaExpression(lambdaExpression)
        } finally {
            inLayout = previous
        }
    }

    override fun visitBinaryExpression(expression: KtBinaryExpression) {
        super.visitBinaryExpression(expression)
        if (!inLayout || expression.operationToken !in assignmentTokens) return
        val target = expression.left ?: return
        if (analyze(expression) { target.isStateWriteTarget(expression.operationToken) }) {
            report(Finding(Entity.from(expression), description))
        }
    }

    override fun visitUnaryExpression(expression: KtUnaryExpression) {
        super.visitUnaryExpression(expression)
        if (!inLayout || expression.operationToken !in incrementTokens) return
        val target = expression.baseExpression ?: return
        if (analyze(expression) { target.isStateWriteTarget(expression.operationToken) }) {
            report(Finding(Entity.from(expression), description))
        }
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (!inLayout || !expression.mayCall(stateMutators)) return
        if (analyze(expression) { expression.isStateMutatorCall() }) {
            report(Finding(Entity.from(expression), description))
        }
    }
}

private fun KtFile.usesComposeUi(): Boolean =
    packageFqName.asString().startsWith("androidx.compose.ui") ||
        importDirectives.any { it.importedFqName?.asString()?.startsWith("androidx.compose.ui") == true }

private val measureScope = ClassId.topLevel(FqName("androidx.compose.ui.layout.MeasureScope"))
private val placementScope = ClassId(
    FqName("androidx.compose.ui.layout"),
    FqName("Placeable.PlacementScope"),
    isLocal = false,
)
private val mutableState = ClassId.topLevel(FqName("androidx.compose.runtime.MutableState"))
private val mutableStateFlow = ClassId.topLevel(FqName("kotlinx.coroutines.flow.MutableStateFlow"))
private val mutableSharedFlow = ClassId.topLevel(FqName("kotlinx.coroutines.flow.MutableSharedFlow"))
private val snapshotStateList = ClassId.topLevel(FqName("androidx.compose.runtime.snapshots.SnapshotStateList"))
private val snapshotStateMap = ClassId.topLevel(FqName("androidx.compose.runtime.snapshots.SnapshotStateMap"))
private val snapshotStateSet = ClassId.topLevel(FqName("androidx.compose.runtime.snapshots.SnapshotStateSet"))

private val assignmentTokens = setOf(
    KtTokens.EQ,
    KtTokens.PLUSEQ,
    KtTokens.MINUSEQ,
    KtTokens.MULTEQ,
    KtTokens.DIVEQ,
    KtTokens.PERCEQ,
)
private val incrementTokens = setOf(KtTokens.PLUSPLUS, KtTokens.MINUSMINUS)
private val stateValueProperties = setOf("value", "intValue", "longValue", "floatValue", "doubleValue")

private val listMutators = setOf(
    "add", "addAll", "clear", "fill", "remove", "removeAll", "removeAt", "removeFirst", "removeFirstOrNull",
    "removeIf", "removeLast", "removeLastOrNull", "removeRange", "replaceAll", "retainAll", "reverse", "set",
    "shuffle", "sort", "sortBy", "sortByDescending", "sortWith",
)
private val mapMutators = setOf(
    "clear", "compute", "computeIfAbsent", "computeIfPresent", "merge", "put", "putAll", "putIfAbsent", "remove",
    "replace", "replaceAll",
)
private val setMutators = setOf("add", "addAll", "clear", "remove", "removeAll", "removeIf", "retainAll")
private val stateFlowMutators = setOf("update", "emit", "tryEmit")
private val sharedFlowMutators = setOf("emit", "tryEmit")
private val stateMutators = listMutators + mapMutators + setMutators + stateFlowMutators

context(session: KaSession)
private fun KtNamedFunction.hasLayoutReceiver(): Boolean = with(session) {
    symbol.receiverParameter?.returnType?.isLayoutScope() == true
}

context(session: KaSession)
private fun KtLambdaExpression.entersLayout(alreadyInLayout: Boolean): Boolean = with(session) {
    val fn = functionLiteral.symbol as? KaFunctionSymbol ?: return@with false
    if (fn.receiverParameter?.returnType?.isLayoutScope() == true) return@with true
    alreadyInLayout && !fn.isComposable() && isSynchronousInlineLambda()
}

context(_: KaSession)
private fun KaFunctionSymbol.isComposable() = annotations.any { it.classId == composableAnnotation }

context(session: KaSession)
private fun KtLambdaExpression.isSynchronousInlineLambda(): Boolean = with(session) {
    val parameterType = inlineParameter()?.returnType ?: return@with false
    parameterType.annotations.none { it.classId == composableAnnotation } && !parameterType.isSuspendFunctionType
}

context(session: KaSession)
private fun KaType.isLayoutScope(): Boolean = with(session) {
    isSubtypeOf(measureScope) || isSubtypeOf(placementScope)
}

context(session: KaSession)
private fun KtExpression.isStateWriteTarget(token: Any?): Boolean = with(session) {
    val target = KtPsiUtil.deparenthesize(this@isStateWriteTarget) ?: return@with false
    if (target is KtArrayAccessExpression) {
        return@with target.arrayExpression?.expressionType?.isSnapshotCollection() == true
    }
    if (token == KtTokens.PLUSEQ || token == KtTokens.MINUSEQ) {
        if (target.expressionType?.isSnapshotCollection() == true) return@with true
    }
    val reference = when (target) {
        is KtNameReferenceExpression -> target
        is KtDotQualifiedExpression -> target.selectorExpression as? KtNameReferenceExpression
        else -> null
    } ?: return@with false
    val receiver = (target as? KtDotQualifiedExpression)?.receiverExpression
    reference.isMutableStateWrite(receiver)
}

context(session: KaSession)
private fun KtNameReferenceExpression.isMutableStateWrite(receiver: KtExpression?): Boolean = with(session) {
    val symbol = resolveSymbol() as? KaVariableSymbol ?: return@with false
    if (symbol is KaPropertySymbol && symbol.isMutableValueProperty(receiver)) return@with true
    val declaration = symbol.psi as? KtProperty ?: return@with false
    declaration.delegateExpression?.expressionType?.isSubtypeOf(mutableState) == true
}

context(session: KaSession)
private fun KaPropertySymbol.isMutableValueProperty(receiver: KtExpression?): Boolean = with(session) {
    val propertyName = name.asString()
    val ownerType = receiver?.expressionType ?: (containingDeclaration as? KaClassSymbol)?.defaultType
        ?: return@with false
    (propertyName in stateValueProperties && ownerType.isSubtypeOf(mutableState)) ||
        (propertyName == "value" && ownerType.isSubtypeOf(mutableStateFlow))
}

context(session: KaSession)
private fun KaType.isSnapshotCollection(): Boolean = with(session) {
    isSubtypeOf(snapshotStateList) || isSubtypeOf(snapshotStateMap) || isSubtypeOf(snapshotStateSet)
}

context(session: KaSession)
private fun KtCallExpression.isStateMutatorCall(): Boolean = with(session) {
    val call = resolveCall() ?: return@with false
    val name = call.signature.symbol.callableId?.callableName?.asString() ?: return@with false
    val receiverType = (call.dispatchReceiver ?: call.extensionReceiver)?.type ?: return@with false
    when {
        receiverType.isSubtypeOf(snapshotStateList) -> name in listMutators
        receiverType.isSubtypeOf(snapshotStateMap) -> name in mapMutators
        receiverType.isSubtypeOf(snapshotStateSet) -> name in setMutators
        receiverType.isSubtypeOf(mutableStateFlow) -> name in stateFlowMutators
        receiverType.isSubtypeOf(mutableSharedFlow) -> name in sharedFlowMutators
        else -> false
    }
}
