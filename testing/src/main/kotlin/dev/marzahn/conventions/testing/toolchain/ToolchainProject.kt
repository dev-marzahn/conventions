package dev.marzahn.conventions.testing.toolchain

import java.io.File
import java.nio.file.FileSystems
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import org.snakeyaml.engine.v2.schema.FailsafeSchema

private const val PROJECT_FILE = "project.yaml"
private const val MODULE_FILE = "module.yaml"
private const val GLOB_CHARACTERS = "*?[]{}"

internal class ToolchainProject private constructor(val root: File, val moduleDirectories: List<File>) {
    companion object {
        fun holding(moduleDirectory: File): ToolchainProject =
            generateSequence(moduleDirectory) { it.parentFile }
                .firstOrNull { it.resolve(PROJECT_FILE).isFile }
                ?.let { root -> ToolchainProject(root, moduleDirectoriesIn(root)) }
                ?.takeIf { moduleDirectory in it.moduleDirectories }
                ?: ToolchainProject(moduleDirectory, listOf(moduleDirectory))

        private fun moduleDirectoriesIn(root: File): List<File> =
            (listOf(root) + modulesListedIn(root.resolve(PROJECT_FILE)).flatMap { directoriesMatching(it, root) })
                .filter { it.resolve(MODULE_FILE).isFile }
                .map { it.canonicalFile }
                .distinct()

        private fun modulesListedIn(projectFile: File): List<String> {
            val textOnly = LoadSettings.builder().setSchema(FailsafeSchema()).build()
            val project = Load(textOnly).loadFromString(projectFile.readText()) as? Map<*, *>
            return (project?.get("modules") as? List<*>).orEmpty().filterIsInstance<String>()
        }

        private fun directoriesMatching(pathOrGlob: String, root: File): List<File> {
            if (pathOrGlob.none { it in GLOB_CHARACTERS }) return listOf(root.resolve(pathOrGlob))
            val glob = File(pathOrGlob).normalize().invariantSeparatorsPath
            val matcher = FileSystems.getDefault().getPathMatcher("glob:$glob")
            return root.walkTopDown().maxDepth(glob.count { it == '/' } + 1)
                .filter { matcher.matches(it.relativeTo(root).toPath()) }
                .toList()
        }
    }
}
