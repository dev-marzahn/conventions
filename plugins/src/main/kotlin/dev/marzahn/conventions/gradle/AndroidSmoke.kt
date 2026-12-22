package dev.marzahn.conventions.gradle

import com.android.build.api.dsl.ApplicationBuildType
import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.Variant
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.kotlin.dsl.register

internal fun ApplicationExtension.copyReleaseInto(
    smoke: ApplicationBuildType,
    settingsBeforeBuildScript: Set<BuildTypeSetting>,
) {
    val setByApp = smoke.settings() - settingsBeforeBuildScript
    smoke.initWith(buildTypes.getByName(RELEASE_BUILD_TYPE))
    smoke.signingConfig = signingConfigs.getByName(DEBUG_BUILD_TYPE)
    smoke.matchingFallbacks.add(0, RELEASE_BUILD_TYPE)
    failOnLostSettings(setByApp - smoke.settings())
}

private fun failOnLostSettings(lost: Set<BuildTypeSetting>) {
    if (lost.isEmpty()) return
    throw GradleException(
        "The smoke build type is a copy of release, which would replace what its own block sets: " +
            lost.map { it.name }.distinct().joinToString(", ") + ". Set it after the copy instead: " +
            "androidComponents { finalizeDsl { it.buildTypes.getByName(\"$SMOKE_BUILD_TYPE\").apply { ... } } }",
    )
}

internal fun Project.letWalkSeeLaunchableApps(walk: Variant) {
    val writeManifest = tasks.register<WriteTextFile>("write${walk.name.capitalized()}LaunchableAppsManifest") {
        description = "Writes the manifest that lets the walk find the app it starts."
        text.set(LAUNCHABLE_APPS_MANIFEST)
    }
    walk.sources.manifests.addGeneratedManifestFile(writeManifest, WriteTextFile::file)
}

private val LAUNCHABLE_APPS_MANIFEST =
    """
    |<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    |    <queries>
    |        <intent>
    |            <action android:name="android.intent.action.MAIN" />
    |            <category android:name="android.intent.category.LAUNCHER" />
    |        </intent>
    |        <intent>
    |            <action android:name="android.intent.action.MAIN" />
    |            <category android:name="android.intent.category.LEANBACK_LAUNCHER" />
    |        </intent>
    |    </queries>
    |</manifest>
    |
    """.trimMargin()
