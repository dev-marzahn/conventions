package dev.marzahn.conventions.gradle.impact

import java.io.File
import java.util.jar.JarFile

internal class ModuleClassFiles(val path: String, val classFiles: List<ClassFile>) {
    companion object {
        fun read(path: String, directoriesAndJars: Iterable<File>): ModuleClassFiles =
            ModuleClassFiles(path, directoriesAndJars.flatMap(::classFilesIn))

        private fun classFilesIn(root: File): List<ClassFile> = when {
            root.isDirectory ->
                root.walk().filter { it.extension == "class" }.map { ClassFile.read(it.readBytes()) }.toList()
            root.isFile -> JarFile(root).use { jar ->
                jar.entries().asSequence().filter { it.name.endsWith(".class") }
                    .map { entry -> ClassFile.read(jar.getInputStream(entry).use { it.readBytes() }) }
                    .toList()
            }
            else -> emptyList()
        }
    }
}
