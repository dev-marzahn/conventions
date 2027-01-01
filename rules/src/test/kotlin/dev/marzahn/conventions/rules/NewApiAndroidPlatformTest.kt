package dev.marzahn.conventions.rules

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class NewApiAndroidPlatformTest {
    @get:Rule
    val project = TemporaryFolder()

    private val platform = File(System.getProperty("conventions.androidPlatform"))

    private fun findings(source: String): List<String> {
        project.source("main", "Use", source)
        project.source(
            "main",
            "RequiresApi",
            """
            package androidx.annotation

            annotation class RequiresApi(val value: Int)
            """,
        )
        val config = project.newFile("detekt.yml").apply {
            writeText(
                """
                conventions:
                  active: true
                  NewApi:
                    active: true
                    minSdk: 29
                    apiDatabase: '${platform.resolve("data/api-versions.xml")}'
                """.trimIndent(),
            )
        }
        return detektFindings(project.root.resolve("src"), config, listOf(platform.resolve("android.jar")))
            .sortedBy { it.location.source.line }
            .map { it.message.substringBefore(" (minSdk") }
    }

    @Test
    fun `a newer static field read when the app runs is reported`() {
        assertEquals(
            listOf(
                "android/os/Build.SOC_MODEL requires API 31",
                "android/os/Build.SKU requires API 31",
                "android/os/Build.SOC_MODEL requires API 31",
                "android/os/Build.SKU requires API 31",
                "android/os/Build.SOC_MODEL requires API 31",
                "android/graphics/Bitmap\$CompressFormat.WEBP_LOSSY requires API 30",
            ),
            findings(
                """
                import android.graphics.Bitmap
                import android.os.Build
                import android.os.Build.SKU
                import android.os.Build.SOC_MODEL

                val qualifiedModel: String = Build.SOC_MODEL
                val qualifiedSku: String = Build.SKU
                val importedModel: String = SOC_MODEL
                val importedSku: String = SKU
                val referencedModel = Build::SOC_MODEL
                val enumEntry = Bitmap.CompressFormat.WEBP_LOSSY
                """,
            ),
        )
    }

    @Test
    fun `newer methods and instance fields are reported`() {
        assertEquals(
            listOf(
                "android/content/Context.getAttributionTag()Ljava/lang/String; requires API 30",
                "android/content/pm/ApplicationInfo.compileSdkVersion requires API 31",
                "android/os/Environment.getStorageDirectory()Ljava/io/File; requires API 30",
                "android/os/Environment.getStorageDirectory()Ljava/io/File; requires API 30",
            ),
            findings(
                """
                import android.content.Context
                import android.content.pm.ApplicationInfo
                import android.os.Environment

                fun method(context: Context) = context.attributionTag
                fun instanceField(app: ApplicationInfo) = app.compileSdkVersion
                fun staticMethod() = Environment.getStorageDirectory()
                val staticMethodReference = Environment::getStorageDirectory
                """,
            ),
        )
    }

    @Test
    fun `a static member the Android build backports is not reported`() {
        assertEquals(
            emptyList(),
            findings(
                """
                import android.os.Build
                import java.util.Objects

                val list = java.util.List.of("a")
                fun fallback(text: String?) = Objects.requireNonNullElse(text, "b")
                fun remainder(dividend: Long, divisor: Int) = Math.floorMod(dividend, divisor)
                val remainderReference: (Long, Int) -> Int = Math::floorMod
                val fullLevel = Build.VERSION.SDK_INT_FULL
                fun majorLevel(full: Int) = Build.getMajorSdkVersion(full)
                fun minorLevel(full: Int) = Build.getMinorSdkVersion(full)
                """,
            ),
        )
    }

    @Test
    fun `a constant the compiler copies into the app is not reported`() {
        assertEquals(
            emptyList(),
            findings(
                """
                import android.Manifest
                import android.content.Intent
                import android.content.Intent.ACTION_CREATE_NOTE
                import android.os.Build

                val permission = Manifest.permission.POST_NOTIFICATIONS
                val action = Intent.ACTION_CREATE_NOTE
                val importedAction = ACTION_CREATE_NOTE
                val referencedAction = Intent::ACTION_CREATE_NOTE
                val level = Build.VERSION_CODES.TIRAMISU
                """,
            ),
        )
    }

    @Test
    fun `a static field that exists wherever it is read is not reported`() {
        assertEquals(
            emptyList(),
            findings(
                """
                import android.os.Build
                import androidx.annotation.RequiresApi

                fun guarded() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else null

                @RequiresApi(31)
                fun required(): String = Build.SKU

                fun old(): String = Build.MODEL
                """,
            ),
        )
    }
}
