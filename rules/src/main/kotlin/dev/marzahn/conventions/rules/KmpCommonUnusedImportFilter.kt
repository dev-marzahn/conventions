@file:OptIn(KaExperimentalApi::class)

package dev.marzahn.conventions.rules

import dev.detekt.api.Detektion
import dev.detekt.api.FileProcessListener
import dev.detekt.api.Issue
import dev.detekt.api.SetupContext
import dev.detekt.api.valueOrDefault
import java.io.File
import java.nio.file.Path
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.analysis.api.symbols.KaCallableSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassLikeSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaConstructorSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaFunctionSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaPropertySymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSamConstructorSymbol
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtPackageDirective
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType

class KmpCommonUnusedImportFilter : FileProcessListener {
    override val id: String = "KmpCommonUnusedImportFilter"

    private var sharedSourceRoots: List<Path> = emptyList()
    private var basePath: Path = Path.of("").toAbsolutePath()

    override fun init(context: SetupContext) {
        basePath = context.basePath.toFile().canonicalFile.toPath()
        sharedSourceRoots = context.config
            .subConfig(CONVENTIONS_SECTION)
            .valueOrDefault(SHARED_SOURCE_ROOTS_KEY, emptyList<String>())
            .map { basePath.resolve(it).toFile().canonicalFile.toPath() }
    }

    override fun onFinish(files: List<KtFile>, result: Detektion): Detektion {
        val sharedFiles = sharedFilesByPath(files, result)
        if (sharedFiles.isEmpty()) return result
        val filtered = result.issues.filterNot { issue ->
            issue.isUnusedImport() && isCommonNeededImport(issue, sharedFiles)
        }
        return if (filtered.size == result.issues.size) result else result.withIssues(filtered)
    }

    private fun sharedFilesByPath(files: List<KtFile>, result: Detektion): Map<Path, KtFile> {
        if (sharedSourceRoots.isEmpty() || result.issues.none(Issue::isUnusedImport)) return emptyMap()
        return files
            .associateBy { File(it.virtualFilePath).canonicalFile.toPath() }
            .filterKeys { filePath -> sharedSourceRoots.any { root -> filePath.startsWith(root) } }
    }

    private fun isCommonNeededImport(
        issue: Issue,
        sharedFilesByPath: Map<Path, KtFile>,
    ): Boolean {
        val issuePath = basePath.resolve(issue.location.path).toFile().canonicalFile.toPath()
        val ktFile = sharedFilesByPath[issuePath] ?: return false
        val importDirective = ktFile.importDirectives.firstOrNull { directive ->
            directive.textRange.startOffset == issue.location.text.start &&
                directive.textRange.endOffset == issue.location.text.end
        }
        return importDirective != null && isNeededByCommonCode(ktFile, importDirective)
    }

    private companion object {
        const val CONVENTIONS_SECTION = "conventions"
        const val SHARED_SOURCE_ROOTS_KEY = "kmpSharedSourceRoots"
    }
}

private fun isNeededByCommonCode(
    ktFile: KtFile,
    importDirective: KtImportDirective,
): Boolean {
    val importedFqName = importDirective.importedFqName.takeUnless { importDirective.isAllUnder } ?: return false
    val localName = importDirective.aliasName ?: importedFqName.shortName().asString()
    val references = collectNameReferences(ktFile, localName)
    return references.isNotEmpty() && analyze(ktFile) {
        with(contextOf<KaSession>()) {
            matchesAnyShadowedCandidate(importedFqName, references)
        }
    }
}

private fun collectNameReferences(
    ktFile: KtFile,
    localName: String,
): List<KtNameReferenceExpression> =
    ktFile.collectDescendantsOfType { ref ->
        ref.getReferencedName() == localName &&
            ref.getStrictParentOfType<KtImportDirective>() == null &&
            ref.getStrictParentOfType<KtPackageDirective>() == null
    }

private fun KaSession.matchesAnyShadowedCandidate(
    importedFqName: FqName,
    references: List<KtNameReferenceExpression>,
): Boolean {
    val topLevelExtensions = topLevelExtensionsFor(importedFqName)
    val aliasClassId = expandedAliasClassIdFor(importedFqName)
    return (topLevelExtensions.isNotEmpty() || aliasClassId != null) &&
        references.any { ref ->
            matchesShadowedExtensionOrAlias(ref, topLevelExtensions, aliasClassId)
        }
}

private fun KaSession.topLevelExtensionsFor(importedFqName: FqName): List<KaCallableSymbol> =
    findTopLevelCallables(importedFqName.parent(), importedFqName.shortName())
        .filter { it.isExtension }
        .toList()

private fun KaSession.expandedAliasClassIdFor(importedFqName: FqName): ClassId? =
    findTypeAlias(ClassId.topLevel(importedFqName))
        ?.expandedType
        ?.expandedSymbol
        ?.classId

private fun KaSession.matchesShadowedExtensionOrAlias(
    ref: KtNameReferenceExpression,
    topLevelExtensions: List<KaCallableSymbol>,
    aliasExpandedClassId: ClassId?,
): Boolean {
    val symbol = ref.resolveSymbol() ?: return false
    val matchesExtension = symbol is KaCallableSymbol && topLevelExtensions.any { isShadowedByMember(it, symbol) }
    val matchesAlias = aliasExpandedClassId != null && when (symbol) {
        is KaClassLikeSymbol -> symbol.classId == aliasExpandedClassId
        is KaConstructorSymbol -> symbol.containingClassId == aliasExpandedClassId
        is KaSamConstructorSymbol -> symbol.returnType.expandedSymbol?.classId == aliasExpandedClassId
        else -> false
    }
    return matchesExtension || matchesAlias
}

private fun KaSession.isShadowedByMember(
    extension: KaCallableSymbol,
    member: KaCallableSymbol,
): Boolean {
    val memberOwner = member.callableId?.classId
    val extensionReceiver = extension.receiverParameter?.returnType?.expandedSymbol?.classId
    return memberOwner != null && extensionReceiver == memberOwner && when {
        extension is KaPropertySymbol && member is KaPropertySymbol -> true
        extension is KaFunctionSymbol && member is KaFunctionSymbol ->
            hasMatchingParameters(extension, member)
        else -> false
    }
}

private fun KaSession.hasMatchingParameters(
    extension: KaFunctionSymbol,
    member: KaFunctionSymbol,
): Boolean =
    extension.valueParameters.size == member.valueParameters.size &&
        extension.valueParameters.zip(member.valueParameters).all { (extParam, memberParam) ->
            extParam.returnType.semanticallyEquals(memberParam.returnType)
        }

private fun Issue.isUnusedImport(): Boolean =
    ruleInstance.ruleSetId.value == "style" && ruleInstance.id == "UnusedImport"

private fun Detektion.withIssues(issues: List<Issue>): Detektion =
    Detektion(
        issues = issues,
        rules = rules,
        notifications = notifications,
        metrics = metrics,
        userData = userData,
    )
