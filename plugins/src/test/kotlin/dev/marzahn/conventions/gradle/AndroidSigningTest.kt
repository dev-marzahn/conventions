package dev.marzahn.conventions.gradle

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import org.gradle.testkit.runner.GradleRunner
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class AndroidSigningTest {
    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun `release builds sign with the four environment variables while debug keeps the debug key`() {
        setupApp()
        val keystore = createKeystore(
            file = dir.newFile("release.jks"),
            storePassword = "store-secret",
            alias = "release-test",
            keyPassword = "key-secret",
            dname = "CN=Conventions Release Test, O=Conventions, C=US",
        )
        val env = mapOf(
            "ANDROID_KEYSTORE_FILE" to keystore.absolutePath,
            "ANDROID_KEYSTORE_PASSWORD" to "store-secret",
            "ANDROID_KEY_ALIAS" to "release-test",
            "ANDROID_KEY_PASSWORD" to "key-secret",
        )

        gradleRunner(env, "assembleRelease", "assembleDebug").build()

        val releaseApk = apkIn("build/outputs/apk/release")
        assertFalse(releaseApk.name.contains("unsigned"), "Expected a signed release APK, got ${releaseApk.name}")
        assertApkSignedBy(releaseApk, "CN=Conventions Release Test")
        assertDebugApkSignedWithDebugKey()
    }

    @Test
    fun `release builds stay unsigned when no signing variable is set while debug keeps the debug key`() {
        setupApp()

        gradleRunner(emptyMap(), "assembleRelease", "assembleDebug").build()

        val releaseApk = apkIn("build/outputs/apk/release")
        assertEquals("sample-release-unsigned.apk", releaseApk.name)
        val releaseCert = verifyApk(releaseApk)
        assertNotEquals(0, releaseCert.exitCode, "Expected unsigned release APK, got:\n${releaseCert.output}")
        assertContains(releaseCert.output, "DOES NOT VERIFY")
        assertContains(releaseCert.output, "ERROR: Missing META-INF/MANIFEST.MF")
        assertDebugApkSignedWithDebugKey()
    }

    @Test
    fun `incomplete signing variables fail release with each missing name while debug keeps the debug key`() {
        setupApp()
        val partialEnv = mapOf(
            "ANDROID_KEYSTORE_FILE" to dir.newFile("unused.jks").absolutePath,
            "ANDROID_KEY_ALIAS" to "release-test",
            "ANDROID_KEY_PASSWORD" to "",
        )

        val failure = gradleRunner(partialEnv, "assembleRelease").buildAndFail()
        val missingLine = failure.output.lineSequence().firstOrNull {
            "missing environment variables" in it
        }.orEmpty()
        assertContains(missingLine, "ANDROID_KEYSTORE_PASSWORD")
        assertContains(missingLine, "ANDROID_KEY_PASSWORD")
        assertFalse("ANDROID_KEYSTORE_FILE" in missingLine, missingLine)
        assertFalse("ANDROID_KEY_ALIAS" in missingLine, missingLine)
        assertTrue(apksIn("build/outputs/apk/release").isEmpty())

        gradleRunner(partialEnv, "assembleDebug").build()
        assertDebugApkSignedWithDebugKey()
    }

    private fun setupApp() {
        val sample = SampleBuild(
            dir.root,
            "conventions.android-app",
            """
            android {
                namespace = "sample.app"
                defaultConfig.versionCode = 1
            }
            """,
        )
        sample.write(
            "src/main/AndroidManifest.xml",
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <application android:name="sample.App" android:icon="@android:drawable/ic_menu_info_details" />
            </manifest>
            """,
        )
        sample.write("src/main/kotlin/sample/App.kt", "package sample\nclass App : android.app.Application()")
    }

    private fun assertDebugApkSignedWithDebugKey() {
        assertApkSignedBy(apkIn("build/outputs/apk/debug"), "CN=Android Debug")
    }

    private fun assertApkSignedBy(apk: File, expectedSigner: String) {
        val cert = verifyApk(apk)
        assertEquals(0, cert.exitCode, cert.output)
        assertContains(cert.output, expectedSigner)
    }

    private fun gradleRunner(overrides: Map<String, String>, vararg tasks: String): GradleRunner {
        val env = System.getenv()
            .filterKeys { it !in SIGNING_ENV_VARS }
            .toMutableMap()
        env.putAll(overrides)
        return GradleRunner.create()
            .withProjectDir(dir.root)
            .withEnvironment(env)
            .withArguments(*tasks, "--stacktrace", "--configuration-cache")
            .forwardOutput()
    }

    private fun apksIn(relativeDir: String): List<File> =
        dir.root.resolve(relativeDir).walk().filter { it.isFile && it.extension == "apk" }.toList()

    private fun apkIn(relativeDir: String): File {
        val apks = apksIn(relativeDir)
        assertEquals(1, apks.size, "Expected one APK in $relativeDir, found $apks")
        return apks.single()
    }

    private fun createKeystore(
        file: File,
        storePassword: String,
        alias: String,
        keyPassword: String,
        dname: String,
    ): File {
        file.delete()
        val result = exec(
            keytool().absolutePath,
            "-genkeypair",
            "-storetype",
            "JKS",
            "-keystore",
            file.absolutePath,
            "-storepass",
            storePassword,
            "-alias",
            alias,
            "-keypass",
            keyPassword,
            "-keyalg",
            "RSA",
            "-keysize",
            "2048",
            "-validity",
            "1",
            "-dname",
            dname,
        )
        assertEquals(0, result.exitCode, "keytool failed:\n${result.output}")
        return file
    }

    private fun verifyApk(apk: File): ProcessOutput =
        exec(apkSigner().absolutePath, "verify", "--print-certs", apk.absolutePath)

    private fun keytool(): File {
        val executable = if (isWindows()) "keytool.exe" else "keytool"
        return File(System.getProperty("java.home"), "bin/$executable")
    }

    private fun apkSigner(): File {
        val sdkRoot = requireNotNull(System.getenv("ANDROID_HOME")) {
            "ANDROID_HOME is unset."
        }
        val buildTools = File(sdkRoot, "build-tools")
        val executable = if (isWindows()) "apksigner.bat" else "apksigner"
        val signer = buildTools.listFiles()
            ?.filter { it.isDirectory }
            ?.sortedByDescending { it.name }
            ?.map { File(it, executable) }
            ?.firstOrNull { it.isFile }
        return requireNotNull(signer) { "No $executable found under $buildTools" }
    }

    private fun isWindows(): Boolean =
        System.getProperty("os.name").startsWith("Windows", ignoreCase = true)

    private fun exec(vararg command: String): ProcessOutput {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        return ProcessOutput(process.waitFor(), output)
    }

    private data class ProcessOutput(val exitCode: Int, val output: String)

    private companion object {
        val SIGNING_ENV_VARS = setOf(
            "ANDROID_KEYSTORE_FILE",
            "ANDROID_KEYSTORE_PASSWORD",
            "ANDROID_KEY_ALIAS",
            "ANDROID_KEY_PASSWORD",
        )
    }
}
