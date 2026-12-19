@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider
import dev.detekt.api.config
import java.io.File
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.resolution.KaCompoundArrayAccessCall
import org.jetbrains.kotlin.analysis.api.resolution.KaCompoundVariableAccessCall
import org.jetbrains.kotlin.analysis.api.resolution.KaFunctionCall
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaConstructorSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSyntheticJavaPropertySymbol
import org.jetbrains.kotlin.builtins.jvm.JavaToKotlinClassMap
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtConstructorDelegationCall
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtOperationReferenceExpression
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtReferenceExpression
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry
import org.jetbrains.kotlin.psi.KtUnaryExpression
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType

class ConventionsRuleSetProvider : RuleSetProvider {
    override val ruleSetId = RuleSetId("conventions")
    override fun instance() = RuleSet(ruleSetId, listOf(::NewApi))
}

class NewApi(config: Config) : Rule(config, "Platform members newer than minSdk."), RequiresAnalysisApi {
    private val minSdk: Int by config(0)
    private val apiDatabase: String by config("")
    private val database by lazy { ApiDatabase.load(apiDatabase) }

    override fun preVisit(root: KtFile) {
        require(minSdk > 0 && File(apiDatabase).let { it.isFile && it.canRead() }) {
            "conventions.NewApi requires a positive minSdk and a readable apiDatabase (SDK data/api-versions.xml)"
        }
    }

    override fun visitReferenceExpression(expression: KtReferenceExpression) {
        super.visitReferenceExpression(expression)
        if (expression.getStrictParentOfType<KtImportDirective>() != null) return
        inspect(expression) { members(expression) }
    }

    override fun visitConstructorDelegationCall(call: KtConstructorDelegationCall) {
        super.visitConstructorDelegationCall(call)
        inspect(call) { listOfNotNull(call.resolveSymbol()) }
    }

    override fun visitSuperTypeCallEntry(call: KtSuperTypeCallEntry) {
        super.visitSuperTypeCallEntry(call)
        inspect(call) { listOfNotNull(call.resolveSymbol()) }
    }

    private fun inspect(element: KtElement, members: KaSession.() -> List<KaCallableSymbol>) {
        analyze(element) {
            val session = contextOf<KaSession>()
            for (symbol in session.members()) {
                checkMember(session, element, with(session) { symbol.fakeOverrideOriginal })
            }
        }
    }

    private fun checkMember(session: KaSession, expression: KtElement, member: KaCallableSymbol) {
        val owner = member.jvmOwner() ?: return
        if (owner !in database || owner == "android/os/Build\$VERSION_CODES") return
        val signature = session.signature(member)
        val since = database.since(owner, signature)
        if (since != null && since > minSdk && since > VersionGuards(session, expression).level()) {
            report(Finding(Entity.from(expression), "$owner.$signature requires API ${since.level()} (minSdk $minSdk)"))
        }
    }
}

private fun Double.level() = if (this % 1.0 == 0.0) toInt().toString() else toString()

private fun KaCallableSymbol.jvmOwner(): String? {
    val owner = (if (this is KaConstructorSymbol) containingClassId else callableId?.classId) ?: return null
    val javaOwner = JavaToKotlinClassMap.mapKotlinToJava(owner.asSingleFqName().toUnsafe()) ?: owner
    return javaOwner.asString().replace('.', '$')
}

private fun KaSession.members(expression: KtReferenceExpression): List<KaCallableSymbol> = when (expression) {
    is KtOperationReferenceExpression -> operatorMembers(expression)
    is KtArrayAccessExpression -> if (handledByOperator(expression)) emptyList()
        else listOfNotNull(expression.resolveSymbol())
    is KtNameReferenceExpression -> nameMembers(expression)
    else -> emptyList()
}

private fun KaSession.nameMembers(expression: KtNameReferenceExpression): List<KaCallableSymbol> {
    val call = expression.parent as? KtCallExpression
    val symbol = if (call?.calleeExpression == expression) call.resolveSymbol() else expression.resolveSymbol()
    return if (symbol is KaSyntheticJavaPropertySymbol) accessors(expression, symbol)
    else listOfNotNull(symbol as? KaCallableSymbol)
}

private fun KaSession.operatorMembers(expression: KtOperationReferenceExpression): List<KaCallableSymbol> {
    val call = when (val operation = expression.parent) {
        is KtBinaryExpression -> operation.resolveCall()
        is KtUnaryExpression -> operation.resolveCall()
        else -> null
    }
    return when (call) {
        is KaCompoundArrayAccessCall -> listOf(call.getterCall, call.operationCall, call.setterCall).map { it.symbol }
        is KaCompoundVariableAccessCall -> listOf(call.operationCall.symbol)
        is KaFunctionCall<*> -> listOf(call.symbol)
        else -> emptyList()
    }
}

private fun KaSession.handledByOperator(array: KtArrayAccessExpression) = when (val parent = array.parent) {
    is KtBinaryExpression -> parent.left == array &&
        (parent.operationToken == KtTokens.EQ || parent.resolveCall() is KaCompoundArrayAccessCall)
    is KtUnaryExpression -> parent.resolveCall() is KaCompoundArrayAccessCall
    else -> false
}

private fun KaSession.accessors(
    reference: KtNameReferenceExpression,
    property: KaSyntheticJavaPropertySymbol,
): List<KaCallableSymbol> {
    val lhs = (reference.parent as? KtQualifiedExpression)?.takeIf { it.selectorExpression == reference } ?: reference
    val parent = lhs.parent
    val getter = property.javaGetterSymbol
    val setter = property.javaSetterSymbol ?: return listOf(getter)
    return when {
        parent is KtBinaryExpression && parent.left == lhs && parent.operationToken == KtTokens.EQ -> listOf(setter)
        parent is KtBinaryExpression && parent.left == lhs &&
            parent.resolveCall() is KaCompoundVariableAccessCall -> listOf(getter, setter)
        parent is KtUnaryExpression && parent.resolveCall() is KaCompoundVariableAccessCall -> listOf(getter, setter)
        else -> listOf(getter)
    }
}

private fun KaSession.signature(member: KaCallableSymbol): String {
    val name = when (member) {
        is KaConstructorSymbol -> "<init>"
        else -> requireNotNull(member.callableId).callableName.asString()
    }
    if (member !is KaFunctionSymbol) return name
    val parameters = member.valueParameters.joinToString("") { it.returnType.mapToJvmTypeDescriptor() }
    val result = when {
        member is KaConstructorSymbol || member.returnType.isUnitType -> "V"
        else -> member.returnType.mapToJvmTypeDescriptor()
    }
    return "$name($parameters)$result"
}
