package dev.marzahn.conventions.gradle

import dev.marzahn.conventions.testing.selection.ChangedFiles
import dev.marzahn.conventions.testing.selection.GitCheckout
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters

internal const val CHANGED_FILES_TASK = "changedFiles"
internal const val REMOTE_DEFAULT_BRANCH = "HEAD"

internal abstract class ChangedFilesSource : ValueSource<String, ChangedFilesSource.Parameters> {
    interface Parameters : ValueSourceParameters {
        val rootDirectory: DirectoryProperty
        val baseBranch: Property<String>
    }

    override fun obtain(): String = ChangedFiles.format(
        GitCheckout(parameters.rootDirectory.get().asFile).changesSince(
            baseBranch = parameters.baseBranch.get(),
            howToNameAnother = "name another branch with `affectedCheck { baseBranch = \"...\" }`",
        ),
    )
}
