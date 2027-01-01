package dev.marzahn.conventions.rules

import com.intellij.openapi.util.Key
import dev.detekt.api.FileProcessListener
import dev.detekt.api.SetupContext
import dev.detekt.api.valueOrDefault
import java.io.File
import java.nio.file.Path
import org.jetbrains.kotlin.psi.KtFile

private val testSourceSet = Regex("""test(?:[A-Z]\w*)?|\w*Test|androidTest[A-Z]\w*""")
private val sourceRoot = Regex("""/src/([^/]+)/(?:kotlin|java)/""")
private val inTestSourceRoot = Key.create<Boolean>("dev.marzahn.conventions.inTestSourceRoot")

internal fun KtFile.isTestSource(): Boolean = getUserData(inTestSourceRoot) ?: namesTestSourceSet(virtualFilePath)

private fun namesTestSourceSet(path: String): Boolean {
    val sourceSet = sourceRoot.findAll(path).lastOrNull()?.groupValues?.get(1)
        ?: path.substringAfterLast("/src/", "").substringBefore('/')
    return testSourceSet.matches(sourceSet)
}

class TestSourceMarker : FileProcessListener {
    override val id: String = "TestSourceMarker"

    private var holdsTestsByRoot: Map<Path, Boolean> = emptyMap()

    override fun init(context: SetupContext) {
        holdsTestsByRoot = context.sourceRoots("mainSourceRoots").associateWith { false } +
            context.sourceRoots("testSourceRoots").associateWith { true }
    }

    override fun onStart(files: List<KtFile>) {
        if (holdsTestsByRoot.isEmpty()) return
        files.forEach { it.putUserData(inTestSourceRoot, holdsTestsByRoot[it.deepestSourceRoot()]) }
    }

    private fun KtFile.deepestSourceRoot(): Path? =
        generateSequence(canonicalPath(), Path::getParent).firstOrNull { it in holdsTestsByRoot }
}

internal fun SetupContext.sourceRoots(key: String): List<Path> =
    config.subConfig("conventions")
        .valueOrDefault(key, emptyList<String>())
        .map { basePath.resolve(it).toFile().canonicalFile.toPath() }

internal fun KtFile.canonicalPath(): Path = File(virtualFilePath).canonicalFile.toPath()
