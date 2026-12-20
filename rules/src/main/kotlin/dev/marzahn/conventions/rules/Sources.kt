package dev.marzahn.conventions.rules

import org.jetbrains.kotlin.psi.KtFile

private val testSource = Regex("""test(?:[A-Z]\w*)?|\w*Test|androidTest[A-Z]\w*""")
private val sourceRoot = Regex("""/src/([^/]+)/(?:kotlin|java)/""")

internal fun KtFile.isTestSource(): Boolean {
    val sourceSet = sourceRoot.findAll(virtualFilePath).lastOrNull()?.groupValues?.get(1)
        ?: virtualFilePath.substringAfterLast("/src/", "").substringBefore('/')
    return testSource.matches(sourceSet)
}
