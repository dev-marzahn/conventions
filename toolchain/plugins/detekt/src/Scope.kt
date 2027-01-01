package dev.marzahn.conventions.toolchain.detekt

import java.nio.file.Path

internal sealed interface Scope {
    fun filesAmong(files: List<Path>): List<Path>
    fun classesOf(code: OwnClasses, workFolder: Path): ClassesToRead

    data object WholeModule : Scope {
        override fun filesAmong(files: List<Path>) = files
        override fun classesOf(code: OwnClasses, workFolder: Path) =
            ClassesToRead.BesideWholeModule(code.preparedIn(workFolder))
    }

    class ListedFiles(private val listed: Set<Path>) : Scope {
        override fun filesAmong(files: List<Path>) = files.filter { it in listed }
        override fun classesOf(code: OwnClasses, workFolder: Path): ClassesToRead {
            val prepared = code.preparedIn(workFolder)
            return ClassesToRead.BesideListedFiles(prepared, ofUnlistedFiles = code.ofUnlistedFiles(prepared))
        }
    }
}

internal sealed interface ClassesToRead {
    val all: List<Path>

    class BesideWholeModule(override val all: List<Path>) : ClassesToRead

    class BesideListedFiles(prepared: List<Path>, val ofUnlistedFiles: List<Path>) : ClassesToRead {
        override val all = (ofUnlistedFiles + prepared).distinct()
    }
}
