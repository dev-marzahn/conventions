package dev.marzahn.conventions.gradle

import java.io.File
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

@Category(SampleBuilds::class)
class AndroidSmokePluginTest {
    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun `a smoke build is shrunk by the release rules, alone has the fake data and uses release libraries`() {
        val sample = sample()

        sample.run("assembleSmoke", "assembleRelease", "-x", "lintRelease", environment = signingEnvironment())

        val smoke = apk("smoke")
        val release = apk("release")
        listOf(smoke, release).forEach { apk ->
            assertTrue(apk.hasClass("sample.app.KeptByReleaseRule"))
            assertFalse(apk.hasClass("sample.app.Unused"))
            assertFalse(apk.hasClass("sample.app.Renamed"))
            assertEquals(setOf("used resource\n"), apk.textResources)
        }
        val smokeMapping = sample.read("build/outputs/mapping/smoke/mapping.txt")
        assertContains(smokeMapping, Regex("""(?m)^sample\.app\.Renamed -> (?!sample\.app\.Renamed:)"""))
        assertEquals(setOf("release library code", "smoke source code", "fake module code"), smoke.code)
        assertEquals(setOf("release library code", "release source code"), release.code)
    }

    @Test
    fun `a smoke build is signed with the debug key with and without the release signing variables`() {
        val sample = sample()
        val signingVariables = SIGNING_ENV_VARS.associateWith { "release-only" }

        listOf(signingEnvironment(), signingEnvironment(signingVariables)).forEach { environment ->
            sample.run("assembleSmoke", environment = environment)
            assertApkSignedBy(apkFile("smoke"), "CN=Android Debug")
        }
    }

    @Test
    fun `the walk is built outside the app and connects to its smoke build`() {
        val sample = sample()

        sample.run("assembleSmoke")
        val connected = sample.run(":walk:connectedSmokeAndroidTest", "--dry-run").output

        val walk = apk("smoke", module = "walk")
        assertTrue(walk.hasClass("sample.walk.Walk"))
        assertEquals(setOf("release library code"), walk.code, "The walk carries the libraries it shares with the app.")
        assertFalse(apk("smoke").hasClass("sample.walk.Walk"))
        assertContains(
            sample.read("walk/build/intermediates/packaged_manifests/smoke/processSmokeManifest/AndroidManifest.xml"),
            Regex("""<queries>[\s\S]*android\.intent\.category\.LEANBACK_LAUNCHER[\s\S]*</queries>"""),
            "Without the query, Android 11 and newer hide the app from the walk.",
        )
        assertContains(connected, ":packageSmoke ")
        assertFalse(Regex(":package(Debug|Release) ").containsMatchIn(connected), connected)
    }

    @Test
    fun `check, fastCheck and lint leave the smoke build alone`() {
        val checks = sample().run("check", "fastCheck", "lint", "--dry-run").output

        val smokeTasks = Regex("""^:\S*smoke\S*""", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))
            .findAll(checks).map { it.value }.toList()
        assertContains(checks, ":testDebugUnitTest ")
        assertEquals(emptyList(), smokeTasks)
    }

    @Test
    fun `settings in the app's own smoke block fail the build, unless release has them or finalizeDsl sets them`() {
        val lost = sample(
            """
            android.buildTypes {
                configureEach { manifestPlaceholders["shared"] = "same everywhere" }
                getByName("smoke") {
                    applicationIdSuffix = ".smoke"
                    isMinifyEnabled = false
                    buildConfigField("String", "FAKE_DATA", "\"on\"")
                }
            }
            """,
        ).runAndFail("help").output
        val kept = sample(
            """
            android.buildTypes.configureEach { manifestPlaceholders["shared"] = "same everywhere" }
            androidComponents.finalizeDsl {
                it.buildTypes.getByName("smoke").applicationIdSuffix = ".smoke"
            }
            """,
        )
        kept.run("processSmokeMainManifest")

        assertContains(lost, "sets: applicationIdSuffix, isMinifyEnabled, buildConfigField FAKE_DATA. Set it after")
        assertContains(lost, "finalizeDsl")
        assertContains(
            kept.read("build/intermediates/merged_manifest/smoke/processSmokeMainManifest/AndroidManifest.xml"),
            "package=\"sample.app.smoke\"",
        )
    }

    @Test
    fun `detekt holds the walk to the rules of test code`() {
        val sample = sample()
        sample.run(":walk:detektNonDebug")
        sample.write("walk/src/main/kotlin/sample/walk/Empty.kt", "package sample.walk\n\nfun empty() {}")

        assertContains(sample.runAndFail(":walk:detektNonDebug").output, "[EmptyFunctionBlock]")
    }

    private fun sample(appConfiguration: String = "") =
        SampleBuild(
            dir.root,
            "conventions.android-app",
            APP_BUILD_SCRIPT.trimIndent() + "\n" + appConfiguration.trimIndent(),
        ).apply {
            include("library", "fakes", "walk")
            write("proguard-rules.pro", "-keep class sample.app.KeptByReleaseRule")
            write("src/main/AndroidManifest.xml", APP_MANIFEST)
            write("src/main/kotlin/sample/app/App.kt", APP)
            write("src/main/res/raw/used.txt", "used resource")
            write("src/main/res/raw/unused.txt", "unused resource")
            write("library/build.gradle.kts", libraryBuildScript("sample.library"))
            listOf("debug", "release").forEach { buildType ->
                write(
                    "src/$buildType/kotlin/sample/app/Data.kt",
                    printing("sample.app", "data", "$buildType source code"),
                )
                write(
                    "library/src/$buildType/kotlin/sample/library/Library.kt",
                    printing("sample.library", "library", "$buildType library code"),
                )
            }
            write(
                "src/smoke/kotlin/sample/app/Data.kt",
                """
                package sample.app

                fun data() {
                    println("smoke source code")
                    sample.fakes.fake()
                }
                """,
            )
            write("fakes/build.gradle.kts", libraryBuildScript("sample.fakes"))
            write("fakes/src/main/kotlin/sample/fakes/Fake.kt", printing("sample.fakes", "fake", "fake module code"))
            write("walk/build.gradle.kts", WALK_BUILD_SCRIPT)
            write("walk/src/main/kotlin/sample/walk/Walk.kt", WALK)
        }

    private fun printing(packageName: String, function: String, code: String): String =
        """
        package $packageName

        fun $function() = println("$code")
        """

    private fun libraryBuildScript(namespace: String): String =
        """
        plugins {
            id("com.android.library")
        }

        android {
            namespace = "$namespace"
            compileSdk = 37
            defaultConfig.minSdk = 26
        }
        """

    private fun apkFile(variant: String, module: String = "."): File =
        dir.root.resolve("$module/build/outputs/apk/$variant").walk().single { it.extension == "apk" }

    private fun apk(variant: String, module: String = "."): ApkContent = ApkContent(apkFile(variant, module))

    private class ApkContent(apk: File) {
        private val entries: Map<String, String> = ZipFile(apk).use { zip ->
            zip.entries().asSequence().associate { entry ->
                entry.name to zip.getInputStream(entry).readBytes().toString(Charsets.ISO_8859_1)
            }
        }

        private val dex = entries.filterKeys { it.endsWith(".dex") }.values

        val code: Set<String> = dex.flatMap { CODE_MARKER.findAll(it).map { match -> match.value } }.toSet()

        val textResources: Set<String> =
            entries.filterKeys { it.startsWith("res/") }.values.filter { it.endsWith("resource\n") }.toSet()

        fun hasClass(name: String): Boolean = dex.any { "L${name.replace('.', '/')};" in it }
    }

    private companion object {
        val CODE_MARKER = Regex("(debug|release|smoke|fake) (source|library|module) code")

        const val APP_BUILD_SCRIPT = """
            apply(plugin = "conventions.android-smoke")

            android {
                namespace = "sample.app"
                defaultConfig.versionCode = 1
                buildTypes {
                    release {
                        proguardFiles("proguard-rules.pro")
                    }
                }
            }

            dependencies {
                implementation(project(":library"))
                "smokeImplementation"(project(":fakes"))
            }
            """

        const val APP_MANIFEST = """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <application android:name=".App" android:icon="@android:drawable/ic_menu_info_details">
                    <activity android:name=".MainActivity" android:exported="true">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                </application>
            </manifest>
            """

        const val APP = """
            package sample.app

            import android.app.Activity
            import android.app.Application
            import android.content.ComponentCallbacks
            import android.content.res.Configuration
            import android.os.Bundle
            import android.widget.TextView

            class App : Application() {
                override fun onCreate() {
                    super.onCreate()
                    data()
                    sample.library.library()
                    registerComponentCallbacks(Renamed())
                    println(resources.openRawResource(R.raw.used).available())
                }
            }

            class MainActivity : Activity() {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    setContentView(TextView(this).apply { text = "Sample home" })
                }
            }

            class Renamed : ComponentCallbacks {
                override fun onConfigurationChanged(newConfig: Configuration) = println("changed")

                @Deprecated("Deprecated in Java")
                override fun onLowMemory() = Unit
            }

            class KeptByReleaseRule

            class Unused
            """

        const val WALK_BUILD_SCRIPT = """
            plugins {
                id("conventions.android-smoke-test")
            }

            android {
                namespace = "sample.walk"
                targetProjectPath = ":"
            }

            dependencies {
                implementation(project(":library"))
                implementation(conventions.androidx.test.ext.junit)
                implementation(conventions.androidx.test.runner)
                implementation(conventions.androidx.test.uiautomator)
            }
            """

        const val WALK = """
            package sample.walk

            import android.content.Intent
            import androidx.test.ext.junit.runners.AndroidJUnit4
            import androidx.test.platform.app.InstrumentationRegistry
            import androidx.test.uiautomator.By
            import androidx.test.uiautomator.UiDevice
            import androidx.test.uiautomator.Until
            import org.junit.Assert.assertNotNull
            import org.junit.Test
            import org.junit.runner.RunWith

            @RunWith(AndroidJUnit4::class)
            class Walk {
                @Test
                fun opensHome() {
                    val instrumentation = InstrumentationRegistry.getInstrumentation()
                    val context = instrumentation.context
                    val launch = checkNotNull(context.packageManager.getLaunchIntentForPackage("sample.app"))
                    context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

                    val device = UiDevice.getInstance(instrumentation)

                    assertNotNull(device.wait(Until.findObject(By.text("Sample home")), 10_000))
                }
            }
            """
    }
}
