package dev.marzahn.conventions.gradle

import java.io.File
import kotlin.test.assertEquals

class SampleRepository(private val dir: File) {
    init {
        dir.mkdirs()
        git("init", "--quiet", "--initial-branch=main")
        git("config", "user.name", "Sample")
        git("config", "user.email", "sample@example.com")
        write(
            ".gitignore",
            """
            build/
            .gradle/
            .kotlin/
            """.trimIndent(),
        )
    }

    fun write(path: String, text: String) {
        dir.resolve(path).apply { parentFile.mkdirs() }.writeText(text)
    }

    fun delete(path: String) {
        check(dir.resolve(path).delete()) { "$path is not in the sample repository." }
    }

    fun commit() {
        git("add", "--all")
        git("commit", "--quiet", "--message=Sample")
    }

    fun commitAsRemoteBranch(branch: String) {
        commit()
        git("update-ref", "refs/remotes/origin/$branch", "HEAD")
    }

    fun commitAsRemoteDefaultBranch() {
        commitAsRemoteBranch("main")
        git("symbolic-ref", "refs/remotes/origin/HEAD", "refs/remotes/origin/main")
    }

    fun git(vararg arguments: String) {
        val process = ProcessBuilder("git", *arguments)
            .directory(dir)
            .redirectErrorStream(true)
            .apply { environment() += mapOf("GIT_CONFIG_GLOBAL" to "/dev/null", "GIT_CONFIG_NOSYSTEM" to "1") }
            .start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "git ${arguments.joinToString(" ")}: $output")
    }
}
