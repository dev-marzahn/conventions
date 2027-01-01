package dev.marzahn.conventions.toolchain.version

import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import org.junit.jupiter.api.io.TempDir

class GenerateAppVersionTest {
    @TempDir
    lateinit var sourceDirectory: Path

    private val sourceFile get() = sourceDirectory.resolve("dev/marzahn/conventions/version/AppVersion.kt")

    @Test
    fun `a module that stops generating code loses the class of its earlier build`() {
        generateAppVersion(generateCode = true, sourceDirectory)
        assertContains(sourceFile.readText(), "public object AppVersion")

        generateAppVersion(generateCode = false, sourceDirectory)

        assertFalse(sourceFile.exists())
    }

    @Test
    fun `a module that never generated code has no class`() {
        generateAppVersion(generateCode = false, sourceDirectory)

        assertFalse(sourceFile.exists())
    }
}
