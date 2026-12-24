package dev.marzahn.conventions.gradle

import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.ApplicationVariant
import com.android.build.api.variant.FilterConfiguration.FilterType
import com.android.build.api.variant.VariantOutput
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.kotlin.dsl.getByType

private const val VERSION_PROPERTY = "conventionsVersion"
private const val VERSION_WITHOUT_PROPERTY = "0.0.0"

private const val ANDROID_VERSION_CODE_LIMIT = 2_100_000_000
private const val HIGHEST_PUBLISHED_CODE_OF_0_0_0 = 10_000
private const val CODES_PER_PATCH = 100
private const val CODES_PER_MINOR = 100 * CODES_PER_PATCH
private const val CODES_PER_MAJOR = 100 * CODES_PER_MINOR
private const val MAX_MINOR_AND_PATCH = 99
private const val MAX_MAJOR =
    (ANDROID_VERSION_CODE_LIMIT - HIGHEST_PUBLISHED_CODE_OF_0_0_0) / CODES_PER_MAJOR - 1

private val VERSION = Regex("""v?((\d+)\.(\d+)\.(\d+)(?:\+\d+\.[0-9a-f]{7,40})?)""")

internal enum class SplitAbi(val id: String, val codeOffset: Int) {
    ArmeabiV7a("armeabi-v7a", codeOffset = 1),
    X86("x86", codeOffset = 2),
    Arm64V8a("arm64-v8a", codeOffset = 3),
    X8664("x86_64", codeOffset = 4),
    ;

    companion object {
        fun of(id: String): SplitAbi = entries.find { it.id == id }
            ?: throw GradleException(
                "No versionCode for the ABI split $id; the known ABIs are ${entries.joinToString { it.id }}.",
            )
    }
}

internal data class AppVersion(val name: String, val code: Int) {
    fun codeFor(abi: SplitAbi): Int = code + abi.codeOffset

    companion object {
        fun parse(text: String): AppVersion {
            val match = VERSION.matchEntire(text)
                ?: throw GradleException("$VERSION_PROPERTY is '$text', but must be X.Y.Z or X.Y.Z+N.<sha>.")
            val (name, major, minor, patch) = match.destructured

            fun part(label: String, digits: String, max: Int): Int =
                digits.toIntOrNull()?.takeIf { it <= max } ?: throw GradleException(
                    "$VERSION_PROPERTY is '$text', but its $label number can be at most $max " +
                        "to fit Android's versionCode limit of $ANDROID_VERSION_CODE_LIMIT.",
                )

            return AppVersion(
                name = name,
                code = HIGHEST_PUBLISHED_CODE_OF_0_0_0 +
                    part("first", major, MAX_MAJOR) * CODES_PER_MAJOR +
                    part("second", minor, MAX_MINOR_AND_PATCH) * CODES_PER_MINOR +
                    part("third", patch, MAX_MINOR_AND_PATCH) * CODES_PER_PATCH,
            )
        }
    }
}

internal fun Project.useSharedVersion(android: ApplicationExtension) {
    val version = AppVersion.parse(providers.gradleProperty(VERSION_PROPERTY).getOrElse(VERSION_WITHOUT_PROPERTY))
    android.defaultConfig.versionName = version.name
    extensions.getByType<ApplicationAndroidComponentsExtension>().onVariants { variant ->
        if (!android.setsVersionCodeOf(variant)) {
            variant.outputs.forEach { output ->
                output.versionCode.set(output.splitAbi()?.let(version::codeFor) ?: version.code)
            }
        }
    }
}

private fun ApplicationExtension.setsVersionCodeOf(variant: ApplicationVariant): Boolean =
    defaultConfig.versionCode != null ||
        variant.productFlavors.any { (_, flavor) -> productFlavors.getByName(flavor).versionCode != null }

private fun VariantOutput.splitAbi(): SplitAbi? =
    filters.find { it.filterType == FilterType.ABI }?.let { SplitAbi.of(it.identifier) }
