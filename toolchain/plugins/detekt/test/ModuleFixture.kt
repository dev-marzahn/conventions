package dev.marzahn.conventions.toolchain.detekt

import android.os.Build
import java.io.File
import java.net.URI
import java.net.URL
import java.nio.file.FileSystems
import java.nio.file.Path
import java.util.spi.ToolProvider
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.Path
import kotlin.io.path.copyTo
import kotlin.io.path.copyToRecursively
import kotlin.io.path.createDirectories
import kotlin.io.path.createParentDirectories
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Asserter
import kotlinx.coroutines.CoroutineScope
import org.jetbrains.amper.plugins.Classpath
import org.jetbrains.amper.plugins.CompilationClasspath
import org.jetbrains.amper.plugins.CompilationSources
import org.jetbrains.amper.plugins.CompilationType
import org.jetbrains.amper.plugins.CompilationType.Main
import org.jetbrains.amper.plugins.CompilationType.Test
import org.jetbrains.amper.plugins.Dependency
import org.jetbrains.amper.plugins.Platform
import org.jetbrains.amper.plugins.Platform.Android
import org.jetbrains.amper.plugins.Platform.IosArm64
import org.jetbrains.amper.plugins.Platform.Jvm
import org.jetbrains.amper.plugins.PlatformClasspaths
import org.jetbrains.amper.plugins.PlatformSources

internal class SourceSet(val platform: Platform, val compilation: CompilationType, vararg val folders: String)

internal val jvmLibrary = listOf(SourceSet(Jvm, Main, "src"), SourceSet(Jvm, Test, "test"))

internal val androidApp = listOf(
    SourceSet(Android, Main, "src", "src@debug", "src@release", "src@smoke"),
    SourceSet(Android, Test, "test"),
)

internal val jvmAndAndroidLibrary = listOf(
    SourceSet(Jvm, Main, "src", "src@jvm"),
    SourceSet(Jvm, Test, "test", "test@jvm"),
    SourceSet(Android, Main, "src", "src@android"),
    SourceSet(Android, Test, "test", "test@android"),
    SourceSet(IosArm64, Main, "src", "src@ios"),
    SourceSet(IosArm64, Test, "test", "test@ios"),
)

internal val iosLibrary = listOf(SourceSet(IosArm64, Main, "src"), SourceSet(IosArm64, Test, "test"))

internal class CompilerFixture(
    override val jvmRelease: String = "17",
    override val explicitApi: String = "disable",
) : CompilerSettings {
    override val languageVersion = null
    override val apiVersion = null
    override val progressiveMode = false
    override val optIns = null
    override val freeCompilerArgs = null
}

internal class ModuleFixture(
    private val project: Path,
    private val sourceSets: List<SourceSet>,
    override val compiler: CompilerSettings = CompilerFixture(),
    ruleSetJars: List<Path> = emptyList(),
) : ModuleCode {
    private val module = (project / "library").createDirectories()
    private val androidPlatform = project / "sdk/platforms/android-36"
    private val artifacts = project / "build/artifacts/CompiledJvmArtifact"
    private val compiledForAndroid = (artifacts / "libraryandroiddebug/kotlin-abi").createDirectories()
    private val baselines = project / "build/baselines"
    private val reports = project / "build/reports"

    override val moduleName = "library"
    override val moduleFolder = "$module"
    override val projectFolder = "$project"
    override val moduleFile = module / "module.yaml"
    override val minSdk = "29"

    override val sources = object : PlatformSources {
        override val from: Dependency.Local get() = error("The tasks read only the folders")
        override val sources = sourceSets.map { sourceSet ->
            object : CompilationSources {
                override val platform = sourceSet.platform
                override val compilation = sourceSet.compilation
                override val sourceDirectories = sourceSet.folders.map { module / it }
            }
        }
    }

    override val classpaths = object : PlatformClasspaths {
        override val from: Dependency.Local get() = error("The tasks read only the files")
        override val classpaths = sourceSets.filter { it.platform != IosArm64 }.map { sourceSet ->
            object : CompilationClasspath {
                override val platform = sourceSet.platform
                override val compilation = sourceSet.compilation
                override val resolvedFiles = buildList {
                    add(locationOf(Unit::class.java))
                    add(locationOf(CoroutineScope::class.java))
                    if (sourceSet.compilation == Test) add(locationOf(Asserter::class.java))
                    if (sourceSet.platform == Android) add(androidPlatform / "android.jar")
                    if (sourceSet.platform == Android && sourceSet.compilation == Test) add(compiledForAndroid)
                }
            }
        }
    }

    override val ruleSets = object : Classpath {
        override val dependencies: List<Dependency> get() = error("The tasks read only the files")
        override val resolvedFiles = ruleSetJars
    }

    init {
        moduleFile.writeText("product: kmp/lib\n")
        if (sourceSets.any { it.platform == Android }) writeAndroidPlatform()
    }

    fun write(path: String, text: String) {
        (module / path).createParentDirectories().writeText(text)
    }

    fun writeForProject(path: String, text: String) {
        (project / path).createParentDirectories().writeText(text)
    }

    fun addCompiledForAndroid(type: Class<*>) = addCompiled(type, compiledForAndroid)

    fun addCompiledTests(artifact: String, vararg types: Class<*>) {
        val classes = (artifacts / artifact / "kotlin-output").createDirectories()
        types.forEach { addCompiled(it, classes) }
    }

    private fun addCompiled(type: Class<*>, classes: Path) {
        val path = "${type.name.replace('.', '/')}.class"
        (locationOf(type) / path).copyTo((classes / path).createParentDirectories())
    }

    fun read(path: String): String = (module / path).readText()

    fun has(path: String): Boolean = (module / path).exists()

    fun check(listOfFiles: Path? = null) {
        lookAtModule(this, baselines)
        reports.toFile().deleteRecursively()
        detekt.check(this, configs, baselines, listOfFiles, reports)
    }

    fun findings(listOfFiles: Path? = null): List<String> {
        val failure = runCatching { check(listOfFiles) }.exceptionOrNull()
        if (failure != null && failure !is IllegalStateException) throw failure
        return reports.listDirectoryEntries().sorted().flatMap { report ->
            reportedFile.findAll(report.readText()).flatMap { file ->
                reportedRule.findAll(file.value).map {
                    "${report.nameWithoutExtension}: ${file.groupValues[1].substringAfter("library/")} ${it.groupValues[1]}"
                }
            }
        }
    }

    fun writeBaselines() = detekt.writeBaselines(this, configs)

    private val configs get() = listOf(project / "config/detekt/detekt.yml", module / "detekt.yml")

    @OptIn(ExperimentalPathApi::class)
    private fun writeAndroidPlatform() {
        val androidJar = (androidPlatform / "android.jar").createParentDirectories()
        FileSystems.newFileSystem(androidJar, mapOf("create" to "true")).use { jar ->
            val java = FileSystems.getFileSystem(URI("jrt:/")).getPath("/modules/java.base/java")
            listOf("lang", "util").forEach { name ->
                java.resolve(name)
                    .copyToRecursively(jar.getPath("/java/$name").createParentDirectories(), followLinks = false)
            }
            (locationOf(Build::class.java) / "android").copyToRecursively(jar.getPath("/android"), followLinks = false)
        }
        (androidPlatform / "data/api-versions.xml").createParentDirectories().writeText(
            """
            <api version="3">
                <class name="android/os/Device" since="1">
                    <method name="&lt;init>()V"/>
                    <method name="start()V" since="33"/>
                </class>
            </api>
            """.trimIndent(),
        )
    }
}

private val reportedFile = Regex("""<file name="([^"]+)">.*?</file>""", RegexOption.DOT_MATCHES_ALL)
private val reportedRule = Regex("""source="detekt\.([^"]+)"""")

private val detekt: ToolProvider by lazy { detektLoadedOnceFrom(classpathWithoutTheTestRunner()) }

private fun classpathWithoutTheTestRunner(): List<URL> =
    System.getProperty("java.class.path").split(File.pathSeparator)
        .map { Path(it).toAbsolutePath() }
        .dropWhile { it != locationOf(ModuleFixture::class.java) }
        .map { it.toUri().toURL() }

private fun locationOf(type: Class<*>): Path = File(type.protectionDomain.codeSource.location.toURI()).toPath()
