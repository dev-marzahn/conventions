@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import com.intellij.psi.PsiField
import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import java.io.File
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.resolution.KaCompoundArrayAccessCall
import org.jetbrains.kotlin.analysis.api.resolution.KaCompoundVariableAccessCall
import org.jetbrains.kotlin.analysis.api.resolution.KaFunctionCall
import org.jetbrains.kotlin.analysis.api.resolution.KaSimpleCall
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.analysis.api.symbols.KaBackingFieldSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassLikeSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassifierSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaConstructorSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaEnumEntrySymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaJavaFieldSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSyntheticJavaPropertySymbol
import org.jetbrains.kotlin.analysis.api.symbols.markers.KaNamedSymbol
import org.jetbrains.kotlin.analysis.api.types.KaIntersectionType
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.analysis.api.types.KaTypeParameterType
import org.jetbrains.kotlin.builtins.jvm.JavaToKotlinClassMap
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtConstructorDelegationCall
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtOperationReferenceExpression
import org.jetbrains.kotlin.psi.KtReferenceExpression
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry
import org.jetbrains.kotlin.psi.KtUnaryExpression
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType

class NewApi(config: Config) :
    Rule(config, "Platform members, and members annotated @RequiresApi, newer than minSdk."),
    RequiresAnalysisApi {
    private val minSdk: Int by config(0)
    private val apiDatabase: String by config("")
    private val unchangedClasses: UnchangedClasses by config(emptyList<String>()) { UnchangedClasses(it) }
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
        inspect(call) { listOfNotNull(call.resolveSymbol()?.let(::ReferencedMember)) }
    }

    override fun visitSuperTypeCallEntry(call: KtSuperTypeCallEntry) {
        super.visitSuperTypeCallEntry(call)
        inspect(call) { listOfNotNull(call.resolveSymbol()?.let(::ReferencedMember)) }
    }

    private fun inspect(element: KtElement, members: KaSession.() -> List<ReferencedMember>) {
        analyze(element) {
            val session = contextOf<KaSession>()
            for (reference in session.members()) {
                checkMember(session, element, reference)
            }
        }
    }

    private fun checkMember(session: KaSession, expression: KtElement, reference: ReferencedMember) {
        val member = with(session) { reference.symbol.fakeOverrideOriginal }
        val requirements = listOfNotNull(
            platformRequirement(session, member, reference.receiver),
            declaredRequirement(session, expression, member),
        ).filter { it.api > minSdk }
        if (requirements.isEmpty()) return
        val guarded = VersionGuards(session, expression, unchangedClasses).level()
        for (requirement in requirements.filter { it.api > guarded }) {
            report(Finding(Entity.from(expression), requirement.message(minSdk)))
        }
    }

    private fun platformRequirement(
        session: KaSession,
        member: KaCallableSymbol,
        receiver: KaType?,
    ): Requirement? {
        val declaredOwner = member.ownerClassId?.jvmOwner?.takeIf { it in database } ?: return null
        val signature = session.signature(member)
        val owners = when {
            member.isCopiedIntoCaller || member.mayBeBackported(declaredOwner, signature) -> emptyList()
            receiver == null || member.needsNoInstance -> listOf(declaredOwner)
            else -> with(session) { platformOwners(receiver) }.ifEmpty { listOf(declaredOwner) }
        }
        return owners
            .mapNotNull { owner -> database.since(owner, signature)?.let { Requirement("$owner.$signature", it) } }
            .minByOrNull { it.api }
    }

    private fun KaSession.platformOwners(type: KaType): List<String> {
        val owners = mutableListOf<String>()
        val visited = HashSet<KaClassifierSymbol>()
        val queue = ArrayDeque<KaType>()
        queue.add(type)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst().lowerBoundIfFlexible()
            val symbol = current.expandedSymbol ?: (current as? KaTypeParameterType)?.symbol
            val owner = (symbol as? KaClassSymbol)?.classId?.jvmOwner
            when {
                current is KaIntersectionType -> queue.addAll(current.conjuncts)
                symbol != null && !visited.add(symbol) -> Unit
                owner != null && owner in database -> owners.add(owner)
                else -> queue.addAll(current.directSupertypes)
            }
        }
        return owners
    }

    private fun declaredRequirement(session: KaSession, expression: KtElement, member: KaCallableSymbol): Requirement? =
        with(session) {
            val name = calleeName(member) ?: return null
            declaredApi(member, accessAt(expression), REQUIRING_ANNOTATIONS)?.let { Requirement(name, it.toDouble()) }
        }
}

private val BACKPORTED_BUILD_MEMBERS = setOf(
    "android/os/Build.getMajorSdkVersion(I)I",
    "android/os/Build.getMinorSdkVersion(I)I",
    "android/os/Build\$VERSION.SDK_INT_FULL",
)

private data class ReferencedMember(val symbol: KaCallableSymbol, val receiver: KaType? = null)

private data class Requirement(val member: String, val api: Double) {
    fun message(minSdk: Int) = "$member requires API ${api.level()} (minSdk $minSdk)"
}

private fun Double.level(): String = if (this % 1.0 == 0.0) toInt().toString() else toString()

private fun KaSession.calleeName(member: KaCallableSymbol): String? = when (member) {
    is KaConstructorSymbol -> className(member)?.let { "$it.<init>" }
    is KaBackingFieldSymbol -> calleeName(member.owningProperty)
    is KaNamedSymbol -> member.callableId?.asSingleFqName()?.asString() ?: member.name.asString()
    else -> null
}

private fun KaSession.className(constructor: KaConstructorSymbol): String? =
    constructor.containingClassId?.asSingleFqName()?.asString()
        ?: (constructor.containingDeclaration as? KaNamedSymbol)?.name?.asString()

private val KaCallableSymbol.ownerClassId: ClassId?
    get() = if (this is KaConstructorSymbol) containingClassId else callableId?.classId

private val ClassId.jvmOwner: String
    get() = (JavaToKotlinClassMap.mapKotlinToJava(asSingleFqName().toUnsafe()) ?: this)
        .asString()
        .replace('.', '$')

private val KaCallableSymbol.isCopiedIntoCaller: Boolean
    get() = this is KaJavaFieldSymbol && isStatic && (psi as? PsiField)?.computeConstantValue() != null

private fun KaCallableSymbol.mayBeBackported(owner: String, signature: String): Boolean =
    "$owner.$signature" in BACKPORTED_BUILD_MEMBERS ||
        this is KaNamedFunctionSymbol && isStatic && owner.startsWith("java/")

private val KaCallableSymbol.needsNoInstance: Boolean
    get() = when (this) {
        is KaJavaFieldSymbol -> isStatic
        is KaNamedFunctionSymbol -> isStatic
        is KaEnumEntrySymbol, is KaConstructorSymbol -> true
        else -> false
    }

private val KaSimpleCall<*, *>.referenced: ReferencedMember
    get() = ReferencedMember(symbol, dispatchReceiver?.type)

private fun KaSession.members(expression: KtReferenceExpression): List<ReferencedMember> = when (expression) {
    is KtOperationReferenceExpression -> operatorMembers(expression)
    is KtArrayAccessExpression -> if (handledByOperator(expression)) emptyList()
        else listOfNotNull(
            (expression.resolveCall() as? KaSimpleCall<*, *>)?.referenced
                ?: (expression.resolveSymbol() as? KaCallableSymbol)?.let(::ReferencedMember),
        )
    is KtNameReferenceExpression -> nameMembers(expression)
    else -> emptyList()
}

private fun KaSession.nameMembers(expression: KtNameReferenceExpression): List<ReferencedMember> {
    val parent = expression.parent
    val target = when {
        parent is KtCallableReferenceExpression && parent.callableReference == expression -> parent
        parent is KtCallExpression && parent.calleeExpression == expression -> parent
        else -> expression
    }
    val symbol = target.resolveSymbol() as? KaCallableSymbol ?: return emptyList()
    val resolved = (target.resolveCall() as? KaSimpleCall<*, *>)?.referenced
    val receiver = resolved?.receiver
        ?: (target as? KtCallableReferenceExpression)?.let(::unboundReferenceReceiver)
    return if (symbol is KaSyntheticJavaPropertySymbol) {
        accessors(expression, symbol).map { ReferencedMember(it, receiver) }
    } else {
        listOf(resolved?.takeIf { it.receiver != null } ?: ReferencedMember(symbol, receiver))
    }
}

private fun KaSession.unboundReferenceReceiver(reference: KtCallableReferenceExpression): KaType? =
    reference.receiverExpression?.let { receiver ->
        val target = (receiver as? KtDotQualifiedExpression)?.selectorExpression ?: receiver
        ((target as? KtReferenceExpression)?.resolveSymbol() as? KaClassLikeSymbol)?.defaultType
    }

private fun KaSession.operatorMembers(expression: KtOperationReferenceExpression): List<ReferencedMember> {
    val call = when (val operation = expression.parent) {
        is KtBinaryExpression -> operation.resolveCall()
        is KtUnaryExpression -> operation.resolveCall()
        else -> null
    }
    return when (call) {
        is KaCompoundArrayAccessCall -> listOf(call.getterCall, call.operationCall, call.setterCall)
            .map { it.referenced }
        is KaCompoundVariableAccessCall -> listOf(call.operationCall.referenced)
        is KaFunctionCall<*> -> listOf(call.referenced)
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
    val access = access(reference)
    return listOfNotNull(
        property.javaGetterSymbol.takeIf { access.reads },
        property.javaSetterSymbol?.takeIf { access.writes },
    )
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
