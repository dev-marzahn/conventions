package dev.marzahn.gloriana.detekt

import com.intellij.psi.PsiElement
import org.jetbrains.kotlin.psi.KtAnnotated
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.psiUtil.isAncestor
import org.jetbrains.kotlin.psi.psiUtil.parents
import org.jetbrains.kotlin.psi.psiUtil.siblings

class VersionGuards(private val target: PsiElement) {
  fun guaranteedLevel(): Int = target.parents.maxOfOrNull(::levelGuaranteedBy) ?: 0

  private fun levelGuaranteedBy(ancestor: PsiElement): Int = when (ancestor) {
    is KtIfExpression -> branchGuard(ancestor)
    is KtBlockExpression -> earlyReturnGuard(ancestor)
    is KtAnnotated -> annotationGuard(ancestor)
    else -> 0
  }

  private fun branchGuard(ifExpression: KtIfExpression): Int {
    val condition = ifExpression.condition?.text ?: return 0
    return when {
      ifExpression.then?.isAncestor(target) == true -> level(atLeast, condition, exact = ">=")
      ifExpression.`else`?.isAncestor(target) == true -> level(below, condition, exact = "<")
      else -> 0
    }
  }

  private fun earlyReturnGuard(block: KtBlockExpression): Int {
    val statement = block.statements.firstOrNull { it.isAncestor(target) } ?: return 0
    return statement.siblings(forward = false, withItself = false)
      .filterIsInstance<KtIfExpression>()
      .filter { it.`else` == null && it.then.exits() }
      .maxOfOrNull { level(below, it.condition?.text.orEmpty(), exact = "<") }
      ?: 0
  }

  private fun annotationGuard(annotated: KtAnnotated): Int =
    annotated.annotationEntries
      .filter { it.shortName?.asString() in levelAnnotations }
      .maxOfOrNull { entry -> entry.valueArguments.firstOrNull()?.getArgumentExpression()?.text?.let(::apiLevel) ?: 0 }
      ?: 0

  private fun PsiElement?.exits(): Boolean =
    this is KtReturnExpression || (this is KtBlockExpression && statements.singleOrNull() is KtReturnExpression)

  private fun level(pattern: Regex, condition: String, exact: String): Int {
    val match = pattern.find(condition) ?: return 0
    val value = apiLevel(match.groupValues[2]) ?: return 0
    return if (match.groupValues[1] == exact) value else value + 1
  }

  private companion object {
    val atLeast = Regex("""SDK_INT\s*(>=|>)\s*([\w.]+)""")
    val below = Regex("""SDK_INT\s*(<|<=)\s*([\w.]+)""")
    val levelAnnotations = setOf("RequiresApi", "TargetApi")
    val codeNames = mapOf(
      "O" to 26, "O_MR1" to 27, "P" to 28, "Q" to 29, "R" to 30, "S" to 31, "S_V2" to 32,
      "TIRAMISU" to 33, "UPSIDE_DOWN_CAKE" to 34, "VANILLA_ICE_CREAM" to 35, "BAKLAVA" to 36, "CINNAMON_BUN" to 37,
    )

    fun apiLevel(text: String): Int? = text.toIntOrNull() ?: codeNames[text.substringAfterLast('.')]
  }
}
