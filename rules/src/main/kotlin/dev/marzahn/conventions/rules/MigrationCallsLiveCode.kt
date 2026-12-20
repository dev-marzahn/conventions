@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import java.lang.module.ModuleFinder
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.resolution.KaCompoundArrayAccessCall
import org.jetbrains.kotlin.analysis.api.resolution.KaCompoundVariableAccessCall
import org.jetbrains.kotlin.analysis.api.resolution.KaFunctionCall
import org.jetbrains.kotlin.analysis.api.resolution.KaSimpleOrMultiCall
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaConstructorSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbolLocation
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtConstructor
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtTreeVisitorVoid
import org.jetbrains.kotlin.psi.KtUnaryExpression

class MigrationCallsLiveCode(config: Config) :
    Rule(
        config,
        "Do not call live code from a database migration; copy the logic it depends on into the migration file.",
    ),
    RequiresAnalysisApi {
    private val migrationBaseClasses: Set<String> by config(emptyList<String>()) { it.toSet() }
    private val migrationFunctions: Set<String> by config(emptyList<String>()) { it.toSet() }
    private val baseClasses by lazy { defaultMigrationBaseClasses + migrationBaseClasses }
    private val baseClassShortNames by lazy { baseClasses.map { it.substringAfterLast('.') }.toSet() }
    private val functionShortNames by lazy { migrationFunctions.map { it.substringAfterLast('.') }.toSet() }

    override fun visit(root: KtFile) {
        if (root.isTestSource()) return
        val candidateTypes = PsiTreeUtil.collectElementsOfType(root, KtClassOrObject::class.java)
            .filter { it.superTypeListEntries.isNotEmpty() || it.name in baseClassShortNames }
        val candidateFunctions = if (migrationFunctions.isEmpty()) emptyList() else {
            PsiTreeUtil.collectElementsOfType(root, KtNamedFunction::class.java)
                .filter { it.name in functionShortNames }
        }
        val candidateFactories = PsiTreeUtil.collectElementsOfType(root, KtCallExpression::class.java)
            .filter { it.mayCall(migrationFactoryShortNames) }
        if (candidateTypes.isEmpty() && candidateFunctions.isEmpty() && candidateFactories.isEmpty()) return

        val findings = analyze(root) {
            val roots = candidateTypes.filter { it.isMigrationType(baseClasses) } +
                candidateFunctions.filter { it.isMigrationFunction(migrationFunctions) } +
                candidateFactories.mapNotNull { it.migrationFactoryArgument() }
            if (roots.isEmpty()) emptyList() else collectLiveCalls(root, roots)
        }
        findings.forEach { call -> report(Finding(Entity.from(call), description)) }
    }
}

private val defaultMigrationBaseClasses = setOf("androidx.room.migration.Migration")
private val migrationFactoryFunctions = setOf("androidx.room.migration.Migration")
private val migrationFactoryShortNames = setOf("Migration")

private val allowedPackagePrefixes = setOf(
    "kotlin",
    "java",
    "androidx.sqlite",
    "androidx.room",
    "android.database",
)

private val allowedClasses = setOf("android.content.ContentValues")

private val standardJavaPlatformPackages: Set<String> by lazy {
    ModuleFinder.ofSystem().findAll()
        .asSequence()
        .filter { it.descriptor().name().startsWith("java.") }
        .flatMap { it.descriptor().exports().asSequence() }
        .filter { !it.isQualified() }
        .map { it.source() }
        .toSet()
}

context(session: KaSession)
private fun KtClassOrObject.isMigrationType(baseClasses: Set<String>): Boolean = with(session) {
    val classSymbol = symbol as? KaClassSymbol ?: return@with false
    if (classSymbol.classId?.asSingleFqName()?.asString() in baseClasses) return@with true
    classSymbol.defaultType.allSupertypes.any { supertype ->
        (supertype as? KaClassType)?.classId?.asSingleFqName()?.asString() in baseClasses
    }
}

context(session: KaSession)
private fun KtNamedFunction.isMigrationFunction(migrationFunctions: Set<String>): Boolean = with(session) {
    symbol.callableId?.asSingleFqName()?.asString() in migrationFunctions
}

context(session: KaSession)
private fun KtCallExpression.migrationFactoryArgument(): KtExpression? = with(session) {
    val call = resolveCall() ?: return@with null
    val symbol = call.symbol
    if (symbol is KaConstructorSymbol) return@with null
    if (symbol.callableId?.asSingleFqName()?.asString() !in migrationFactoryFunctions) return@with null
    call.valueArgumentMapping.entries
        .firstOrNull { (_, param) -> param.name.asString() == "migrate" || param.returnType.isFunctionType }
        ?.key
}

context(session: KaSession)
private fun collectLiveCalls(file: KtFile, roots: List<KtElement>): List<KtExpression> = with(session) {
    val rootSet = roots.toSet()
    val scheduled = LinkedHashSet<KtElement>()
    val queue = ArrayDeque<KtElement>()
    for (root in roots) {
        if (root.parent?.isCoveredBy(rootSet) != true && scheduled.add(root)) {
            queue.add(root)
        }
    }
    val flagged = LinkedHashSet<KtExpression>()

    while (queue.isNotEmpty()) {
        for ((expression, symbol) in queue.removeFirst().resolvedCallees()) {
            when {
                symbol.psi?.containingFile == file -> queue.enqueueHelper(symbol, scheduled)
                symbol.location != KaSymbolLocation.LOCAL && !symbol.isAllowedMigrationApi() -> flagged.add(expression)
            }
        }
    }
    flagged.toList()
}

private fun ArrayDeque<KtElement>.enqueueHelper(symbol: KaFunctionSymbol, scheduled: MutableSet<KtElement>) {
    if (symbol.location == KaSymbolLocation.LOCAL) return
    val helper: KtElement = when (val psi = symbol.psi) {
        is KtNamedFunction -> psi
        is KtConstructor<*> -> psi.getContainingClassOrObject()
        is KtClassOrObject -> psi
        else -> return
    }
    if (!helper.isCoveredBy(scheduled) && scheduled.add(helper)) add(helper)
}

private fun PsiElement.isCoveredBy(scheduled: Set<KtElement>): Boolean {
    var current: PsiElement? = this
    while (current != null && current !is KtFile) {
        if (current in scheduled) return true
        current = current.parent
    }
    return false
}

context(session: KaSession)
private fun KtElement.resolvedCallees(): List<Pair<KtExpression, KaFunctionSymbol>> = with(session) {
    val callees = mutableListOf<Pair<KtExpression, KaFunctionSymbol>>()
    accept(
        object : KtTreeVisitorVoid() {
            override fun visitCallExpression(expression: KtCallExpression) {
                expression.resolveCall()?.symbol?.let { callees.add(expression to it) }
                super.visitCallExpression(expression)
            }

            override fun visitCallableReferenceExpression(expression: KtCallableReferenceExpression) {
                (expression.callableReference.resolveSymbol() as? KaFunctionSymbol)?.let {
                    callees.add(expression to it)
                }
                super.visitCallableReferenceExpression(expression)
            }

            override fun visitBinaryExpression(expression: KtBinaryExpression) {
                expression.resolveCall().functionSymbols().forEach { callees.add(expression to it) }
                super.visitBinaryExpression(expression)
            }

            override fun visitUnaryExpression(expression: KtUnaryExpression) {
                expression.resolveCall().functionSymbols().forEach { callees.add(expression to it) }
                super.visitUnaryExpression(expression)
            }

            override fun visitArrayAccessExpression(expression: KtArrayAccessExpression) {
                if (!expression.handledByOperator()) {
                    (expression.resolveSymbol() as? KaFunctionSymbol)?.let { callees.add(expression to it) }
                }
                super.visitArrayAccessExpression(expression)
            }
        },
    )
    callees
}

private fun KaSimpleOrMultiCall?.functionSymbols(): List<KaFunctionSymbol> = when (this) {
    is KaCompoundArrayAccessCall -> listOf(getterCall.symbol, operationCall.symbol, setterCall.symbol)
    is KaCompoundVariableAccessCall -> listOf(operationCall.symbol)
    is KaFunctionCall<*> -> listOf(symbol)
    else -> emptyList()
}

context(session: KaSession)
private fun KtArrayAccessExpression.handledByOperator(): Boolean = with(session) {
    when (val parent = parent) {
        is KtBinaryExpression -> parent.left == this@handledByOperator &&
            (parent.operationToken == KtTokens.EQ || parent.resolveCall() is KaCompoundArrayAccessCall)
        is KtUnaryExpression -> parent.resolveCall() is KaCompoundArrayAccessCall
        else -> false
    }
}

private fun KaFunctionSymbol.isAllowedMigrationApi(): Boolean {
    val classId = if (this is KaConstructorSymbol) containingClassId else callableId?.classId
    val packageName = if (this is KaConstructorSymbol) {
        containingClassId?.packageFqName?.asString()
    } else {
        callableId?.packageName?.asString()
    }
    return classId?.asSingleFqName()?.asString() in allowedClasses ||
        (packageName != null && (packageName in standardJavaPlatformPackages ||
            allowedPackagePrefixes.any { packageName == it || packageName.startsWith("$it.") }))
}
