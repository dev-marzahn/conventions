package dev.marzahn.conventions.testing.selection

import java.io.File
import java.util.concurrent.CompletableFuture

private const val NUL = '\u0000'

class GitCheckout(private val projectDirectory: File) {
    private class GitResult(val exitCode: Int, val output: String, val error: String)

    fun changesSince(baseBranch: String, howToNameAnother: String): List<ChangedFile> {
        val tracked = trackedChanges(mergeBase("origin/$baseBranch", howToNameAnother))
        val untracked = untrackedFiles().associateWith {
            if (it in tracked) ChangeStatus.MODIFIED else ChangeStatus.ADDED
        }
        val projectInRepository = File(pathInRepository())
        return (tracked + untracked).map { (path, status) ->
            ChangedFile(status, File(path).relativeTo(projectInRepository).invariantSeparatorsPath)
        }
    }

    fun testRunHistory(): TestRunHistory {
        val gitDirectory = projectDirectory.resolve(git("rev-parse", "--git-common-dir").trimEnd('\n'))
        return TestRunHistory(TestRunHistory.directoryIn(gitDirectory, pathInRepository()))
    }

    private fun pathInRepository(): String = git("rev-parse", "--show-prefix").trimEnd('\n')

    private fun mergeBase(baseBranch: String, howToNameAnother: String): String {
        val result = runGit("merge-base", "HEAD", "refs/remotes/$baseBranch")
        check(result.exitCode == 0) {
            "Nothing tells what changed: HEAD and $baseBranch have no merge base here. " +
                "In a shallow clone, fetch the history with `git fetch --unshallow`. If $baseBranch is missing, " +
                "fetch it, run `git remote set-head origin --auto`, or $howToNameAnother. ${result.error}".trimEnd()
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
            else -> error("Git gives $path the unknown status \"$gitStatus\".")
        }
    }

    private fun untrackedFiles(): List<String> =
        git("ls-files", "--others", "--exclude-standard", "--full-name", "-z", ":/").nulSeparated()

    private fun String.nulSeparated(): List<String> = split(NUL).filter { it.isNotEmpty() }

    private fun git(vararg arguments: String): String {
        val result = runGit(*arguments)
        check(result.exitCode == 0) { "`git ${arguments.joinToString(" ")}` failed: ${result.error}" }
        return result.output
    }

    private fun runGit(vararg arguments: String): GitResult {
        val process = ProcessBuilder("git", "--no-optional-locks", *arguments).directory(projectDirectory).start()
        process.outputStream.close()
        val error = CompletableFuture.supplyAsync { process.errorStream.reader().readText() }
        val output = process.inputStream.reader().readText()
        return GitResult(process.waitFor(), output, error.join())
    }
}
