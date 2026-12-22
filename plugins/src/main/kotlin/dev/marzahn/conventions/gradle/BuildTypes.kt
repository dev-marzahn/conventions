package dev.marzahn.conventions.gradle

import com.android.build.api.dsl.ApplicationBuildType
import com.android.builder.model.BaseConfig
import com.android.builder.model.ClassField

internal const val DEBUG_BUILD_TYPE = "debug"
internal const val RELEASE_BUILD_TYPE = "release"
internal const val SMOKE_BUILD_TYPE = "smoke"

internal data class BuildTypeSetting(val name: String, val value: Any)

internal fun ApplicationBuildType.settings(): Set<BuildTypeSetting> =
    singleSettings() + listedSettings() + namedSettings()

private fun ApplicationBuildType.singleSettings(): Set<BuildTypeSetting> =
    mapOf(
        "applicationIdSuffix" to applicationIdSuffix,
        "versionNameSuffix" to versionNameSuffix,
        "signingConfig" to signingConfig?.name,
        "isDebuggable" to isDebuggable,
        "isMinifyEnabled" to isMinifyEnabled,
        "isShrinkResources" to isShrinkResources,
        "isProfileable" to isProfileable,
        "isCrunchPngs" to isCrunchPngs,
        "isJniDebuggable" to isJniDebuggable,
        "isPseudoLocalesEnabled" to isPseudoLocalesEnabled,
        "ndk.debugSymbolLevel" to ndk.debugSymbolLevel,
    ).mapNotNull { (name, value) -> value?.let { BuildTypeSetting(name, it) } }.toSet()

private fun ApplicationBuildType.listedSettings(): Set<BuildTypeSetting> =
    mapOf(
        "proguardFiles" to proguardFiles,
        "testProguardFiles" to testProguardFiles,
        "matchingFallbacks" to matchingFallbacks,
        "ndk.abiFilters" to ndk.abiFilters,
    ).flatMap { (name, values) -> values.map { BuildTypeSetting(name, it) } }.toSet()

private fun ApplicationBuildType.namedSettings(): Set<BuildTypeSetting> {
    val config = this as BaseConfig
    return mapOf(
        "manifestPlaceholders" to manifestPlaceholders,
        "buildConfigField" to config.buildConfigFields.mapValues { it.value.typedValue() },
        "resValue" to config.resValues.mapValues { it.value.typedValue() },
    ).flatMap { (kind, values) -> values.map { (name, value) -> BuildTypeSetting("$kind $name", value) } }.toSet()
}

private fun ClassField.typedValue(): Pair<String, String> = type to value
