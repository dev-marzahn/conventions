package dev.marzahn.gloriana.detekt

import com.intellij.psi.PsiElement

class ApiLevelCheck(private val database: ApiDatabase, private val minSdk: Int) {
  fun violation(element: PsiElement, jvmClass: String, member: String?): String? {
    if (member != null && member.matches(inlinedConstant)) return null
    val classSince = database.classSince(jvmClass) ?: return null
    val required = member?.let { database.memberSince(jvmClass, it) } ?: classSince
    val allowed = maxOf(minSdk, VersionGuards(element).guaranteedLevel())
    if (required <= allowed) return null
    val target = member?.let { "${jvmClass.replace('/', '.')}#$it" } ?: jvmClass.replace('/', '.')
    return "$target requires API ${required.toApiLevel()}, allowed here: $allowed."
  }

  private val inlinedConstant = Regex("[A-Z][A-Z0-9_]*")

  private fun Double.toApiLevel(): String = if (this % 1.0 == 0.0) toInt().toString() else toString()
}
