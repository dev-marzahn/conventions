package dev.marzahn.conventions.rules

import com.intellij.psi.util.PsiTreeUtil
import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.StandardClassIds
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.psiUtil.containingClassOrObject

class RunBlockingOutsideMain(config: Config) :
    Rule(config, "Suspend instead of blocking a thread: runBlocking belongs only in a main function or a test."),
    RequiresAnalysisApi {
    override fun visit(root: KtFile) {
        if (!root.isTestSource()) super.visit(root)
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (expression.mayCall(runBlocking) && analyze(expression) { expression.blocks() && !expression.isInMain() }) {
            report(Finding(Entity.from(expression), description))
        }
    }
}

private val runBlocking = setOf("runBlocking")
private val jvmStatic = ClassId.topLevel(FqName("kotlin.jvm.JvmStatic"))

context(_: KaSession)
private fun KtCallExpression.blocks() = callableName() == "kotlinx.coroutines.runBlocking"

context(_: KaSession)
private fun KtCallExpression.isInMain(): Boolean {
    val outermost = PsiTreeUtil.getTopmostParentOfType(this, KtNamedFunction::class.java)
    return outermost?.name == "main" && (outermost.isTopLevel || outermost.isJvmStaticMain())
}

context(session: KaSession)
private fun KtNamedFunction.isJvmStaticMain(): Boolean {
    val owner = containingClassOrObject as? KtObjectDeclaration
    if (owner == null || owner.isObjectLiteral()) return false
    return with(session) {
        val args = symbol.valueParameters.singleOrNull()
        val stringArgs = when {
            args == null -> false
            args.isVararg -> args.returnType.isStringType
            else -> {
                val array = args.returnType as? KaClassType
                array?.classId == StandardClassIds.Array &&
                    array.typeArguments.singleOrNull()?.type?.isStringType == true
            }
        }
        stringArgs && symbol.annotations.any { it.classId == jvmStatic }
    }
}
