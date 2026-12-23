package dev.marzahn.conventions.gradle

import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import org.gradle.process.ExecOperations

internal const val CHANGED_FILES_TASK = "changedFiles"
internal const val REMOTE_DEFAULT_BRANCH = "HEAD"

private const val NUL = '\u0000'

internal enum class ChangeStatus(val letter: String) {
    ADDED("A"),
    MODIFIED("M"),
    DELETED("D"),
}

internal data class ChangedFile(val status: ChangeStatus, val path: String)

internal object ChangedFiles {
    fun read(file: File): List<ChangedFile> = parse(file.readText())

    fun parse(text: String): List<ChangedFile> =
        text.split('\n').filter { it.isNotEmpty() }.map { line ->
            val (letter, path) = line.split('\t', limit = 2)
            ChangedFile(ChangeStatus.entries.single { it.letter == letter }, path)
        }

    fun format(files: List<ChangedFile>): String =
        files.sortedBy { it.path }.joinToString("") { "${it.status.letter}\t${it.pathOnOneLine()}\n" }

    private fun ChangedFile.pathOnOneLine(): String {
        if ('\n' in path) {
            throw GradleException(
                "affectedCheck lists one file per line, so no file name can hold a line break. " +
                    "Rename this file or let git ignore it: $path",
            )
        }
        return path
    }
}

internal abstract class ChangedFilesSource : ValueSource<String, ChangedFilesSource.Parameters> {
    interface Parameters : ValueSourceParameters {
        val rootDirectory: DirectoryProperty
        val baseBranch: Property<String>
    }

    private class GitResult(val exitCode: Int, val output: String, val error: String)

    @get:Inject
    abstract val execOperations: ExecOperations

    override fun obtain(): String {
        val tracked = trackedChanges(mergeBase())
        val untracked = untrackedFiles().associateWith {
            if (it in tracked) ChangeStatus.MODIFIED else ChangeStatus.ADDED
        }
        val rootInRepository = File(git("rev-parse", "--show-prefix").trimEnd('\n'))
        return ChangedFiles.format(
            (tracked + untracked).map { (path, status) ->
                ChangedFile(status, File(path).relativeTo(rootInRepository).invariantSeparatorsPath)
            },
        )
    }

    private fun mergeBase(): String {
        val baseBranch = "origin/${parameters.baseBranch.get()}"
        val result = runGit("merge-base", "HEAD", "refs/remotes/$baseBranch")
        if (result.exitCode != 0) {
            throw GradleException(
                "affectedCheck can't tell what changed: HEAD and $baseBranch have no merge base here. " +
                    "In a shallow clone, fetch the history with `git fetch --unshallow`. If $baseBranch is missing, " +
                    "fetch it, run `git remote set-head origin --auto`, or name another branch with " +
                    "`affectedCheck { baseBranch = \"...\" }`. ${result.error}".trimEnd(),
            )
        }
        return result.output.trim()
    }

    private fun trackedChanges(mergeBase: String): Map<String, ChangeStatus> =
        git("diff", "--name-status", "--no-renames", "--no-relative", "-z", mergeBase)
            .nulSeparated()
            .chunked(2)
            .associate { (gitStatus, path) -> path to changeStatus(gitStatus, path) }

    private fun changeStatus(gitStatus: String, path: String): ChangeStatus {
        val typeChanged = "T"
        return when (gitStatus) {
            "A" -> ChangeStatus.ADDED
            "M", typeChanged -> ChangeStatus.MODIFIED
            "D" -> ChangeStatus.DELETED
            else -> throw GradleException("affectedCheck doesn't know the status \"$gitStatus\" git gives $path.")
        }
    }

    private fun untrackedFiles(): List<String> =
        git("ls-files", "--others", "--exclude-standard", "--full-name", "-z", ":/").nulSeparated()

    private fun String.nulSeparated(): List<String> = split(NUL).filter { it.isNotEmpty() }

    private fun git(vararg arguments: String): String {
        val result = runGit(*arguments)
        if (result.exitCode != 0) {
            throw GradleException("`git ${arguments.joinToString(" ")}` failed: ${result.error}")
        }
        return result.output
    }

    private fun runGit(vararg arguments: String): GitResult {
        val output = ByteArrayOutputStream()
        val error = ByteArrayOutputStream()
        val execution = execOperations.exec {
            commandLine("git", "--no-optional-locks", *arguments)
            workingDir(parameters.rootDirectory)
            standardOutput = output
            errorOutput = error
            isIgnoreExitValue = true
        }
        return GitResult(execution.exitValue, output.toString(Charsets.UTF_8), error.toString(Charsets.UTF_8))
    }
}
