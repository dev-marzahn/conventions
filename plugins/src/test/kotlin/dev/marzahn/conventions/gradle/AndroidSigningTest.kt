package dev.marzahn.conventions.gradle

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

@Category(SampleBuilds::class)
class AndroidSigningTest {
    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun `release builds sign with the four environment variables while debug keeps the debug key`() {
        val sample = setupApp()
        val keystore = createKeystore(
            file = dir.newFile("release.jks"),
            storePassword = "store-secret",
            alias = "release-test",
            keyPassword = "key-secret",
            dname = "CN=Conventions Release Test, O=Conventions, C=US",
        )
        val env = signingEnvironment(
            mapOf(
                "ANDROID_KEYSTORE_FILE" to keystore.absolutePath,
                "ANDROID_KEYSTORE_PASSWORD" to "store-secret",
                "ANDROID_KEY_ALIAS" to "release-test",
                "ANDROID_KEY_PASSWORD" to "key-secret",
            ),
        )

        sample.run("assembleRelease", "assembleDebug", environment = env)

        val releaseApk = apkIn("build/outputs/apk/release")
        assertFalse(releaseApk.name.contains("unsigned"), "Expected a signed release APK, got ${releaseApk.name}")
        assertApkSignedBy(releaseApk, "CN=Conventions Release Test")
        assertDebugApkSignedWithDebugKey()
    }

    @Test
    fun `release builds stay unsigned when no signing variable is set while debug keeps the debug key`() {
        val sample = setupApp()

        sample.run("assembleRelease", "assembleDebug", environment = signingEnvironment())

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
        val sample = setupApp()
        val partialEnv = signingEnvironment(
            mapOf(
                "ANDROID_KEYSTORE_FILE" to dir.newFile("unused.jks").absolutePath,
                "ANDROID_KEY_ALIAS" to "release-test",
                "ANDROID_KEY_PASSWORD" to "",
            ),
        )

        val failure = sample.runAndFail("assembleRelease", environment = partialEnv)
        val missingLine = failure.output.lineSequence().firstOrNull {
            "missing environment variables" in it
        }.orEmpty()
        assertContains(missingLine, "ANDROID_KEYSTORE_PASSWORD")
        assertContains(missingLine, "ANDROID_KEY_PASSWORD")
        assertFalse("ANDROID_KEYSTORE_FILE" in missingLine, missingLine)
        assertFalse("ANDROID_KEY_ALIAS" in missingLine, missingLine)
        assertTrue(apksIn("build/outputs/apk/release").isEmpty())

        sample.run("assembleDebug", environment = partialEnv)
        assertDebugApkSignedWithDebugKey()
    }

    private fun setupApp(): SampleBuild =
        SampleBuild(
            dir.root,
            "conventions.android-app",
            """
            android {
                namespace = "sample.app"
                defaultConfig.versionCode = 1
            }
            """,
        ).apply {
            write(
                "src/main/AndroidManifest.xml",
                """
                <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                    <application android:name="sample.App" android:icon="@android:drawable/ic_menu_info_details" />
                </manifest>
                """,
            )
            write("src/main/kotlin/sample/App.kt", "package sample\nclass App : android.app.Application()")
        }

    private fun assertDebugApkSignedWithDebugKey() {
        assertApkSignedBy(apkIn("build/outputs/apk/debug"), "CN=Android Debug")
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

    private fun keytool(): File {
        val executable = if (isWindows()) "keytool.exe" else "keytool"
        return File(System.getProperty("java.home"), "bin/$executable")
    }
}
