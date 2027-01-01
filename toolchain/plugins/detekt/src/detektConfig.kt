package dev.marzahn.conventions.toolchain.detekt

import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.name
import kotlin.io.path.pathString
import kotlin.io.path.writeText
import org.jetbrains.amper.plugins.Platform

private const val TESTS_LEFT_OUT_BY_DETEKT = "**/test/**"
private const val RULE_WE_KEEP_OUT_OF_TESTS = "ForbiddenMethodCall"

internal fun ModuleCode.configsFor(
    analysis: Analysis,
    classes: ClassesToRead,
    ownConfigs: List<Path>,
    workFolder: Path,
): List<Path> {
    fun write(name: String, text: String) = (workFolder / name).apply { writeText(text) }
    return buildList {
        add(write("shared.yml", resource("detekt.yml")))
        add(write("flat-sources.yml", resource("flat-sources-detekt.yml")))
        if (analysis.isTest) add(write("tests.yml", rulesSilentInTests().toYaml()))
        add(write("source-roots.yml", mapOf("conventions" to sourceRoots(analysis)).toYaml()))
        addAll(ownConfigs.filter { it.exists() })
        if (ModuleFile(moduleFile).drivesAnApp) add(write("walk.yml", resource("walk-detekt.yml")))
        add(write("module.yml", mapOf("conventions" to inputsOfOurRules(analysis)).toYaml()))
        if (classes is ClassesToRead.BesideListedFiles) {
            add(write("listed-files.yml", resource("changed-only-detekt.yml")))
            add(write("unlisted-files.yml", unchangedClasses(classes.ofUnlistedFiles).toYaml()))
        }
    }
}

private fun unchangedClasses(classes: List<Path>): Map<String, Any> {
    val setting = mapOf("unchangedClasses" to classes.map { it.pathString })
    return mapOf("conventions" to mapOf("NewApi" to setting, "RestatedDesignValue" to setting))
}

private fun rulesSilentInTests(): Map<String, Map<String, Any>> =
    parseYaml(resource("default-detekt-config.yml"))
        .mapValues { (_, rules) ->
            rules.yamlEntries()
                .filter { (rule, settings) -> rule == RULE_WE_KEEP_OUT_OF_TESTS || settings.leavesOutTests() }
                .mapValues { mapOf("excludes" to listOf("**")) }
        }
        .filterValues { it.isNotEmpty() }

private fun Any?.leavesOutTests(): Boolean =
    TESTS_LEFT_OUT_BY_DETEKT in (yamlEntries()["excludes"] as? List<*>).orEmpty()

private fun ModuleCode.sourceRoots(analysis: Analysis): Map<String, Any> =
    mapOf((if (analysis.isTest) "testSourceRoots" else "mainSourceRoots") to analysis.folders.map(::fromProjectFolder))

private fun ModuleCode.inputsOfOurRules(analysis: Analysis): Map<String, Any> = buildMap {
    if (isMultiplatform) {
        val folders = analysis.folders.map(::fromProjectFolder)
        put("kmpSharedSourceRoots", folders.filterNot { it.endsWith("@jvm") || it.endsWith("@android") })
    }
    if (analysis.platform == Platform.Android && !analysis.isTest) {
        put("NewApi", mapOf("active" to true, "minSdk" to minSdk.toInt(), "apiDatabase" to analysis.apiDatabase()))
    }
}

private fun ModuleCode.fromProjectFolder(folder: Path): String =
    Path(projectFolder).relativize(folder).invariantSeparatorsPathString

private fun Analysis.apiDatabase(): String =
    libraries.single { it.name == "android.jar" }.resolveSibling("data/api-versions.xml").pathString

private fun resource(name: String): String =
    checkNotNull(Analysis::class.java.classLoader.getResource(name)) { "$name is missing from the detekt plugin" }
        .readText()
