package dev.marzahn.gloriana.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaConstructorSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSyntheticJavaPropertySymbol
import org.jetbrains.kotlin.idea.references.mainReference
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtPackageDirective
import org.jetbrains.kotlin.psi.KtUserType
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import org.jetbrains.kotlin.lexer.KtTokens

class NewApiResolved(config: Config) :
  Rule(config, "Calls to platform APIs newer than minSdk, found through resolved symbols."),
  RequiresAnalysisApi {
  private val minSdk: Int by config(NewApiByImports.DEFAULT_MIN_SDK)
  private val apiDatabase: String by config("")
  private val check by lazy { ApiLevelCheck(ApiDatabase.load(apiDatabase), minSdk) }

  override fun visitReferenceExpression(expression: org.jetbrains.kotlin.psi.KtReferenceExpression) {
    super.visitReferenceExpression(expression)
    if (expression !is KtNameReferenceExpression || expression.isDeclarationName()) return
    val target = analyze(expression) {
      expression.mainReference.resolveToSymbol()?.let { apiTarget(it, expression.isAssigned()) }
    } ?: return
    check.violation(expression, target.first, target.second)?.let { report(Finding(Entity.from(expression), it)) }
  }

  private fun apiTarget(symbol: KaSymbol, assigned: Boolean): Pair<String, String?>? = when (symbol) {
    is KaSyntheticJavaPropertySymbol -> {
      val accessor = if (assigned) symbol.javaSetterSymbol ?: symbol.javaGetterSymbol else symbol.javaGetterSymbol
      accessor.callableId?.let { id -> id.classId?.let { it.jvmName() to id.callableName.asString() } }
    }
    is KaConstructorSymbol -> symbol.containingClassId?.let { it.jvmName() to "<init>" }
    is KaCallableSymbol -> symbol.callableId?.let { id -> id.classId?.let { it.jvmName() to id.callableName.asString() } }
    is KaClassSymbol -> symbol.classId?.let { it.jvmName() to null }
    else -> null
  }

  private fun KtNameReferenceExpression.isDeclarationName(): Boolean =
    parent is KtUserType ||
      getStrictParentOfType<KtImportDirective>() != null ||
      getStrictParentOfType<KtPackageDirective>() != null

  private fun KtNameReferenceExpression.isAssigned(): Boolean {
    val assignment = (parent as? KtDotQualifiedExpression)?.takeIf { it.selectorExpression == this }?.parent ?: parent
    return assignment is KtBinaryExpression && assignment.operationToken == KtTokens.EQ &&
      (assignment.left == this || assignment.left == parent)
  }

  private fun ClassId.jvmName(): String =
    packageFqName.asString().replace('.', '/') + "/" + relativeClassName.asString().replace('.', '$')

  companion object {
    const val NAME = "NewApiResolved"
  }
}
