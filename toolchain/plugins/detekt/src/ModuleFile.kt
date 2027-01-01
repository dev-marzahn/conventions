package dev.marzahn.conventions.toolchain.detekt

import java.nio.file.Path
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.readText

private const val ANDROID_TEST_PRODUCT = "android/test"
private const val PROJECT_FOLDER_PREFIX = "//"

internal class MissedMinSdk(val block: String, val file: Path)

internal class ModuleFile(private val file: Path) {
    private val entries = parseYaml(file.readText())

    val holdsOnlyTests: Boolean
        get() = ANDROID_TEST_PRODUCT in setOf(entries["product"], entries["product"].yamlEntries()["type"])

    val drivesAnApp: Boolean get() = "testedApp" in entries

    fun minSdksDetektMisses(projectFolder: Path): List<MissedMinSdk> =
        withTemplates(projectFolder).flatMap { it.platformBlocksWithMinSdk() }

    private fun withTemplates(projectFolder: Path): Collection<ModuleFile> {
        val found = linkedMapOf(file.normalize() to this)
        fun addTemplatesOf(applying: ModuleFile) {
            applying.templates(projectFolder).asSequence().filter { it !in found && it.exists() }.forEach { template ->
                addTemplatesOf(ModuleFile(template).also { found[template] = it })
            }
        }
        addTemplatesOf(this)
        return found.values
    }

    private fun templates(projectFolder: Path): List<Path> =
        (entries["apply"] as? List<*>).orEmpty().map { "$it" }.map { template ->
            val inProject = template.removePrefix(PROJECT_FOLDER_PREFIX)
            (if (inProject == template) file.resolveSibling(template) else projectFolder / inProject).normalize()
        }

    private fun platformBlocksWithMinSdk(): List<MissedMinSdk> =
        entries.keys
            .filter { it.startsWith("settings@") && "minSdk" in entries[it].yamlEntries()["android"].yamlEntries() }
            .map { MissedMinSdk(block = it, file = file) }
}
