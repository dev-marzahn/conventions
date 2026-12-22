package dev.marzahn.conventions.gradle

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import java.io.File
import java.security.MessageDigest
import java.util.HexFormat
import net.sourceforge.pmd.cpd.CPDConfiguration
import net.sourceforge.pmd.cpd.CpdAnalysis
import net.sourceforge.pmd.cpd.CpdLexer
import net.sourceforge.pmd.cpd.Match
import net.sourceforge.pmd.cpd.TokenFactory
import net.sourceforge.pmd.lang.LanguagePropertyBundle
import net.sourceforge.pmd.lang.LanguageRegistry
import net.sourceforge.pmd.lang.kotlin.KotlinLanguageModule
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileTree
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.file.SourceDirectorySet
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.util.PatternFilterable
import org.gradle.kotlin.dsl.listProperty
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.the
import org.gradle.language.base.plugins.LifecycleBasePlugin
import org.gradle.work.DisableCachingByDefault
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation

private const val MINIMUM_TOKENS = 17

private fun Project.handWrittenRoot(directory: File, vararg filters: PatternFilterable): KotlinSourceRoot? {
    val buildDirectory = layout.buildDirectory.get().asFile
    if (directory.startsWith(buildDirectory)) return null
    val kotlinFiles: FileTree = fileTree(directory) {
        include("**/*.kt")
        exclude { it.file.startsWith(buildDirectory) }
    }
    return KotlinSourceRoot(
        path = directory.relativeTo(projectDir).invariantSeparatorsPath,
        files = filters.fold(kotlinFiles, FileTree::matching),
    )
}

private fun Project.handWrittenRoots(sources: SourceDirectorySet): List<KotlinSourceRoot> =
    sources.srcDirTrees.mapNotNull { handWrittenRoot(it.dir, it.patterns, sources.filter) }

private fun Project.mainKotlinRoots(): Provider<List<KotlinSourceRoot>> {
    val roots = objects.listProperty<KotlinSourceRoot>()
    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        val main = the<KotlinJvmProjectExtension>().sourceSets.named("main")
        roots.addAll(main.map { handWrittenRoots(it.kotlin) })
    }
    pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
        val kotlin = the<KotlinMultiplatformExtension>()
        roots.addAll(provider {
            kotlin.targets.flatMap { target ->
                target.compilations.findByName(KotlinCompilation.MAIN_COMPILATION_NAME)
                    ?.allKotlinSourceSets.orEmpty()
            }.distinct().flatMap { handWrittenRoots(it.kotlin) }
        })
    }
    pluginManager.withPlugin("com.android.application") {
        the<ApplicationAndroidComponentsExtension>().onVariants { variant ->
            listOfNotNull(variant.sources.kotlin?.static, variant.sources.java?.static).forEach { static ->
                roots.addAll(static.map { directories -> directories.mapNotNull { handWrittenRoot(it.asFile) } })
            }
        }
    }
    return roots
}

internal fun Project.registerCopyPasteCheck(): TaskProvider<CopyPasteCheck> {
    val baseline = layout.projectDirectory.file("config/cpd/baseline.txt")
    val mainRoots = mainKotlinRoots()
    val scan = tasks.register<CopyPasteScan>("cpdReport") {
        sourceRoot.set(layout.projectDirectory)
        sourceRoots.set(mainRoots)
        report.set(layout.buildDirectory.file("reports/cpd/duplicates.txt"))
    }
    val writeBaseline = tasks.register("cpdBaseline") {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Replaces this module's baseline with its current Kotlin duplicates."
        val report = scan.flatMap { it.report }
        inputs.file(report)
        outputs.file(baseline)
        doLast {
            val keys = report.get().asFile.readLines().map { it.substringBefore('\t') }
            baseline.asFile.writeText(keys.sorted().joinToString("") { "$it\n" })
        }
    }
    return tasks.register<CopyPasteCheck>("cpdCheck") {
        mustRunAfter(writeBaseline)
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Fails on new duplicate Kotlin blocks of at least $MINIMUM_TOKENS tokens."
        report.set(scan.flatMap { it.report })
        baselineFiles.from(baseline)
    }
}

class KotlinSourceRoot(
    @get:Input val path: String,
    @get:InputFiles @get:IgnoreEmptyDirectories @get:PathSensitive(PathSensitivity.RELATIVE) val files: FileTree,
)

private class RecordingKotlinLanguage : KotlinLanguageModule() {
    private val endOfFile: String? = null
    private val images = mutableListOf<String?>()

    override fun createCpdLexer(bundle: LanguagePropertyBundle): CpdLexer {
        val lexer = super.createCpdLexer(bundle)
        return CpdLexer { document, factory ->
            lexer.tokenize(document, object : TokenFactory by factory {
                override fun recordToken(image: String, line: Int, column: Int, endLine: Int, endColumn: Int) {
                    factory.recordToken(image, line, column, endLine, endColumn)
                    images.add(image)
                }
            })
            images.add(endOfFile)
        }
    }

    fun matchedCode(match: Match): String = buildString {
        val mark = match.firstMark
        repeat(match.tokenCount) { offset ->
            val image = checkNotNull(images.getOrNull(mark.beginTokenIndex + offset)) {
                "Missing CPD token at ${mark.location.fileId.absolutePath}:${mark.location.startLine}"
            }
            append(image.length).append(':').append(image)
        }
    }
}

@CacheableTask
abstract class CopyPasteScan : DefaultTask() {
    @get:Internal
    abstract val sourceRoot: DirectoryProperty

    @get:Nested
    abstract val sourceRoots: ListProperty<KotlinSourceRoot>

    private fun relativePath(file: File) = file.relativeTo(sourceRoot.get().asFile).invariantSeparatorsPath

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun scan() {
        val files = sourceRoots.get().flatMap { it.files.files }.distinct().sorted()
        if (files.isEmpty()) {
            report.get().asFile.writeText("")
            return
        }
        val language = RecordingKotlinLanguage()
        val config = CPDConfiguration(LanguageRegistry.singleton(language)).apply { minimumTileSize = MINIMUM_TOKENS }
        CpdAnalysis.create(config).use { analysis ->
            files.forEach { check(analysis.files().addFile(it.toPath())) { "CPD could not read ${relativePath(it)}" } }
            analysis.performAnalysis { result ->
                check(result.processingErrors.isEmpty()) { result.processingErrors.joinToString("\n") }
                report.get().asFile.bufferedWriter().use { writer ->
                    result.matches.forEach { writer.appendLine(describe(it, language.matchedCode(it))) }
                }
            }
        }
    }

    private fun describe(match: Match, code: String): String {
        val locations = match.map { it.location }
        val paths = locations.map { relativePath(File(it.fileId.absolutePath)) }
        val digest = MessageDigest.getInstance("SHA-256").digest(code.toByteArray())
        val key = "${HexFormat.of().formatHex(digest)} ${match.tokenCount} ${paths.sorted().joinToString()}"
        val places = paths.zip(locations) { path, location -> "$path:${location.startLine}" }
        return "$key\t${match.tokenCount} tokens: ${places.joinToString()}"
    }
}

@DisableCachingByDefault(because = "Only compares the cached report with the baseline")
abstract class CopyPasteCheck : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val report: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val baselineFiles: ConfigurableFileCollection

    @TaskAction
    fun verify() {
        val baseline = baselineFiles.singleFile
        val keys = if (baseline.exists()) baseline.readLines() else emptyList()
        val known = keys.groupingBy { it }.eachCount().toMutableMap()
        val newCopies = report.get().asFile.readLines().filter { line ->
            val key = line.substringBefore('\t')
            val remaining = known.getOrDefault(key, 0)
            if (remaining > 0) known[key] = remaining - 1
            remaining == 0
        }
        if (newCopies.isNotEmpty()) {
            val details = newCopies.joinToString("\n") { it.substringAfter('\t') }
            throw GradleException("CPD found ${newCopies.size} new Kotlin duplicates:\n$details")
        }
    }
}
