package dev.marzahn.conventions.toolchain.detekt

import java.io.File
import java.io.StringWriter
import java.lang.classfile.Attributes
import java.lang.classfile.ClassFile
import java.nio.file.Path
import javax.tools.ToolProvider
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.createParentDirectories
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.name
import kotlin.io.path.pathString
import kotlin.io.path.readText
import kotlin.io.path.relativeTo
import kotlin.io.path.walk
import kotlin.jvm.optionals.getOrNull

private val packageDeclaration = Regex("""^\s*package\s+([\w.`]+)""", RegexOption.MULTILINE)

internal fun interface OwnClasses {
    fun preparedIn(workFolder: Path): List<Path>

    fun ofUnlistedFiles(prepared: List<Path>): List<Path> = prepared
}

internal class ClassesOfTests(
    private val moduleName: String,
    private val testedClasses: List<Path>,
    private val compiledTests: Path,
) : OwnClasses {
    override fun preparedIn(workFolder: Path): List<Path> = testedClasses

    override fun ofUnlistedFiles(prepared: List<Path>): List<Path> {
        val kotlinClasses = compiledTests / "kotlin-output"
        check(kotlinClasses.exists()) {
            "$moduleName: the tests are not compiled, so detekt can't read the changed ones. " +
                "`./kotlin build` compiles them into $kotlinClasses."
        }
        return listOf(kotlinClasses, compiledTests / "java-output").filter { it.exists() }
    }
}

internal class CompiledVariant(
    private val folder: Path,
    private val sharedFolders: List<Path>,
    private val compiled: List<Path>,
) {
    fun copyWithoutOwnClasses(target: Path): List<Path> {
        val leftOut = listOf(folder).sourceNames() - sharedFolders.sourceNames()
        return compiled.mapIndexed { index, classes ->
            (target / "$index").createDirectories().also { copy ->
                classes.walk()
                    .filterNot { it.extension == "class" && it.sourceName(classes) in leftOut }
                    .forEach { it.copyTo((copy / it.relativeTo(classes).pathString).createParentDirectories()) }
            }
        }
    }

    private fun List<Path>.sourceNames(): Set<SourceName> =
        flatMap { it.filesEndingIn("kt", "java") }.map(::SourceName).toSet()
}

internal class ClassesOfOtherVariant(
    private val moduleName: String,
    private val variantFolder: Path,
    private val checkedVariant: CompiledVariant,
    private val libraries: List<Path>,
    private val jvmRelease: String?,
) : OwnClasses {
    override fun preparedIn(workFolder: Path): List<Path> {
        val shared = checkedVariant.copyWithoutOwnClasses(workFolder / "shared-classes")
        val java = variantFolder.filesEndingIn("java")
        val javaClasses = workFolder / "java-classes"
        return if (java.isNotEmpty() && compiles(java, shared, javaClasses)) shared.plusElement(javaClasses) else shared
    }

    private fun compiles(java: List<Path>, shared: List<Path>, into: Path): Boolean {
        val options = listOf(
            "-proc:none",
            "-nowarn",
            "-classpath", (shared + libraries).joinToString(File.pathSeparator),
            "-d", into.createDirectories().pathString,
        ) + jvmRelease?.let { listOf("--release", it) }.orEmpty()
        val compiler = ToolProvider.getSystemJavaCompiler()
        val messages = StringWriter()
        val isCompiled = compiler.getStandardFileManager(null, null, null).use { files ->
            compiler.getTask(messages, files, null, options, null, files.getJavaFileObjectsFromPaths(java)).call()
        }
        if (!isCompiled) println("$moduleName: detekt can't use the Java code in ${variantFolder.name}:\n$messages")
        return isCompiled
    }
}

private data class SourceName(val packageName: String, val fileName: String) {
    constructor(source: Path) : this(
        packageName = packageDeclaration.find(source.readText())?.groupValues?.get(1)?.replace("`", "").orEmpty(),
        fileName = source.name,
    )
}

private fun Path.sourceName(root: Path): SourceName? =
    ClassFile.of().parse(this).findAttribute(Attributes.sourceFile()).getOrNull()?.let { source ->
        SourceName(
            packageName = parent.relativeTo(root).invariantSeparatorsPathString.replace('/', '.'),
            fileName = source.sourceFile().stringValue(),
        )
    }
