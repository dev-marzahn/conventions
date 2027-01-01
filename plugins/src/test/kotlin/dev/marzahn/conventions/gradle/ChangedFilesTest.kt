package dev.marzahn.conventions.gradle

import dev.marzahn.conventions.testing.selection.ChangeStatus
import dev.marzahn.conventions.testing.selection.ChangedFile
import dev.marzahn.conventions.testing.selection.ChangedFiles
import java.io.File
import java.nio.file.Files
import kotlin.io.path.Path
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFails
import org.gradle.kotlin.dsl.of
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class ChangedFilesTest {
    @get:Rule
    val dir = TemporaryFolder()

    private val root by lazy { dir.root.resolve("repository") }
    private val repository by lazy { SampleRepository(root) }

    @Before
    fun `commit the base`() {
        repository.write("Kept.kt", "class Kept")
        repository.write("Sample.kt", "class Sample")
        repository.commitAsRemoteDefaultBranch()
    }

    private fun changedFiles(
        rootProject: File = root,
        baseBranch: String = REMOTE_DEFAULT_BRANCH,
    ): List<ChangedFile> {
        val project = ProjectBuilder.builder().withProjectDir(dir.newFolder()).build()
        val source = project.providers.of(ChangedFilesSource::class) {
            parameters.rootDirectory.set(rootProject)
            parameters.baseBranch.set(baseBranch)
        }
        val file = dir.newFile()
        file.writeText(source.get())
        return ChangedFiles.read(file)
    }

    private fun added(path: String) = ChangedFile(ChangeStatus.ADDED, path)

    private fun modified(path: String) = ChangedFile(ChangeStatus.MODIFIED, path)

    private fun deleted(path: String) = ChangedFile(ChangeStatus.DELETED, path)

    @Test
    fun `a branch without changes lists nothing`() {
        assertEquals(emptyList(), changedFiles())
    }

    @Test
    fun `committed changes are listed`() {
        repository.write("Sample.kt", "class Edited")
        repository.write("New.kt", "class New")
        repository.commit()

        assertEquals(listOf(added("New.kt"), modified("Sample.kt")), changedFiles())
    }

    @Test
    fun `staged changes are listed`() {
        repository.write("Sample.kt", "class Edited")
        repository.write("New.kt", "class New")
        repository.git("add", "--all")

        assertEquals(listOf(added("New.kt"), modified("Sample.kt")), changedFiles())
    }

    @Test
    fun `an unstaged edit is listed`() {
        repository.write("Sample.kt", "class Edited")

        assertEquals(listOf(modified("Sample.kt")), changedFiles())
    }

    @Test
    fun `untracked files are listed unless git ignores them`() {
        repository.write("module/src/New.kt", "class New")
        repository.write("module/build/Generated.kt", "class Generated")

        assertEquals(listOf(added("module/src/New.kt")), changedFiles())
    }

    @Test
    fun `a renamed file is a deleted and an added one`() {
        repository.git("mv", "Sample.kt", "Renamed.kt")
        repository.commit()

        assertEquals(listOf(added("Renamed.kt"), deleted("Sample.kt")), changedFiles())
    }

    @Test
    fun `a deleted file is listed`() {
        repository.delete("Sample.kt")

        assertEquals(listOf(deleted("Sample.kt")), changedFiles())
    }

    @Test
    fun `a file that git stopped tracking but that is still there is modified`() {
        repository.git("rm", "--quiet", "--cached", "Sample.kt")

        assertEquals(listOf(modified("Sample.kt")), changedFiles())
    }

    @Test
    fun `a file with spaces and umlauts in its name keeps them`() {
        repository.write("Größe der Welt.txt", "42")

        assertEquals(listOf(added("Größe der Welt.txt")), changedFiles())
    }

    @Test
    fun `a file replaced by a symbolic link is modified`() {
        repository.delete("Sample.kt")
        Files.createSymbolicLink(root.resolve("Sample.kt").toPath(), Path("Kept.kt"))

        assertEquals(listOf(modified("Sample.kt")), changedFiles())
    }

    @Test
    fun `a file with a carriage return in its name keeps it`() {
        repository.write("Icon\r", "")

        assertEquals(listOf(added("Icon\r")), changedFiles())
    }

    @Test
    fun `a file with a line break in its name fails and is named`() {
        repository.write("Two\nlines.txt", "42")

        val failure = assertFails { changedFiles() }

        assertContains(failure.stackTraceToString(), "let git ignore it: Two\nlines.txt")
    }

    @Test
    fun `what the base branch gained since the branch left it is not listed`() {
        repository.git("checkout", "--quiet", "-b", "feature")
        repository.git("checkout", "--quiet", "main")
        repository.write("Upstream.kt", "class Upstream")
        repository.commitAsRemoteBranch("main")
        repository.git("checkout", "--quiet", "feature")
        repository.write("Sample.kt", "class Edited")

        assertEquals(listOf(modified("Sample.kt")), changedFiles())
    }

    @Test
    fun `a build can name another base branch`() {
        repository.write("Release.kt", "class Release")
        repository.commitAsRemoteBranch("release/1")
        repository.write("Sample.kt", "class Edited")

        assertEquals(listOf(modified("Sample.kt")), changedFiles(baseBranch = "release/1"))
    }

    @Test
    fun `paths start at the root project when the repository holds more than the build`() {
        repository.write("apps/android/app/New.kt", "class New")
        repository.write("apps/web/index.ts", "export {}")
        repository.write("Sample.kt", "class Edited")

        assertEquals(
            listOf(modified("../../Sample.kt"), added("../web/index.ts"), added("app/New.kt")),
            changedFiles(rootProject = root.resolve("apps/android")),
        )
    }

    @Test
    fun `a shallow clone without a merge base fails and says how to fetch the history`() {
        repository.git("checkout", "--quiet", "-b", "feature")
        repository.write("Sample.kt", "class Edited")
        repository.commit()
        repository.git("checkout", "--quiet", "main")
        repository.write("Upstream.kt", "class Upstream")
        repository.commit()
        repository.git("clone", "--quiet", "--depth=1", "--no-single-branch", "file://$root", "../shallow")
        val shallow = dir.root.resolve("shallow")
        repository.git("-C", "../shallow", "checkout", "--quiet", "feature")

        val failure = assertFails { changedFiles(rootProject = shallow) }

        assertContains(failure.stackTraceToString(), "HEAD and origin/HEAD have no merge base here")
        assertContains(failure.stackTraceToString(), "git fetch --unshallow")
    }
}
