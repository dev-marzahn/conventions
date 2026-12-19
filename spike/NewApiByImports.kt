package dev.marzahn.gloriana.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClassLiteralExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNameReferenceExpression

class NewApiByImports(config: Config) : Rule(
  config,
  "Calls to platform APIs newer than minSdk, found from imports and qualified names only.",
) {
  private val minSdk: Int by config(DEFAULT_MIN_SDK)
  private val apiDatabase: String by config("")
  private val check by lazy { ApiLevelCheck(ApiDatabase.load(apiDatabase), minSdk) }
  private val database by lazy { ApiDatabase.load(apiDatabase) }
  private var imports: Map<String, String> = emptyMap()

  override fun visitKtFile(file: KtFile) {
    imports = file.importDirectives
      .filterNot { it.isAllUnder }
      .mapNotNull { directive ->
        directive.importedFqName?.let { fqName -> (directive.aliasName ?: fqName.shortName().asString()) to fqName.asString() }
      }
      .toMap()
    super.visitKtFile(file)
  }

  override fun visitDotQualifiedExpression(expression: KtDotQualifiedExpression) {
    super.visitDotQualifiedExpression(expression)
    val owner = jvmClass(expression.receiverExpression.text) ?: return
    val member = expression.selectorExpression.memberName() ?: return
    val nested = "$owner$$member"
    if (database.knows(nested)) return
    val name = sequenceOf(member, "get" + member.replaceFirstChar(Char::uppercaseChar))
      .firstOrNull { database.memberSince(owner, it) != null }
      ?: return
    reportIfTooNew(expression, owner, name)
  }

  override fun visitCallExpression(expression: KtCallExpression) {
    super.visitCallExpression(expression)
    if (expression.parent is KtDotQualifiedExpression && (expression.parent as KtDotQualifiedExpression).selectorExpression == expression) return
    val owner = expression.calleeExpression?.text?.let(::jvmClass) ?: return
    reportIfTooNew(expression, owner, null)
  }

  override fun visitClassLiteralExpression(expression: KtClassLiteralExpression) {
    super.visitClassLiteralExpression(expression)
    val owner = expression.receiverExpression?.text?.let(::jvmClass) ?: return
    reportIfTooNew(expression, owner, null)
  }

  private fun reportIfTooNew(expression: KtExpression, owner: String, member: String?) {
    check.violation(expression, owner, member)?.let { report(Finding(Entity.from(expression), it)) }
  }

  private fun KtExpression?.memberName(): String? = when (this) {
    is KtCallExpression -> calleeExpression?.text
    is KtNameReferenceExpression -> getReferencedName()
    else -> null
  }

  private fun jvmClass(sourceName: String): String? {
    val segments = sourceName.split('.')
    val qualified = imports[segments.first()]?.let { (it.split('.') + segments.drop(1)) } ?: segments
    return (qualified.size - 1 downTo 1).asSequence()
      .map { split -> qualified.take(split).joinToString("/") + "/" + qualified.drop(split).joinToString("$") }
      .firstOrNull(database::knows)
  }

  companion object {
    const val NAME = "NewApiByImports"
    const val DEFAULT_MIN_SDK = 26
  }
}
