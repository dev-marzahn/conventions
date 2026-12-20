package dev.marzahn.conventions.gradle

import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.ProviderFactory
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.register
import org.gradle.work.DisableCachingByDefault

private const val ANDROID_KEYSTORE_FILE_ENV = "ANDROID_KEYSTORE_FILE"
private const val ANDROID_KEYSTORE_PASSWORD_ENV = "ANDROID_KEYSTORE_PASSWORD"
private const val ANDROID_KEY_ALIAS_ENV = "ANDROID_KEY_ALIAS"
private const val ANDROID_KEY_PASSWORD_ENV = "ANDROID_KEY_PASSWORD"

private const val RELEASE_SIGNING_CONFIG_NAME = "release"

private sealed interface ReleaseSigningConfig {
    data object Unsigned : ReleaseSigningConfig

    data class Incomplete(val missingVariables: List<String>) : ReleaseSigningConfig

    data class Complete(
        val keystoreFile: String,
        val keystorePassword: String,
        val keyAlias: String,
        val keyPassword: String,
    ) : ReleaseSigningConfig
}

@DisableCachingByDefault(because = "Fails on incomplete signing environment variables and produces no outputs.")
internal abstract class VerifyReleaseSigningTask : DefaultTask() {
    @get:Input
    abstract val missingVariables: ListProperty<String>

    @TaskAction
    fun verify() {
        val missing = missingVariables.get()
        if (missing.isNotEmpty()) {
            throw GradleException(
                "Incomplete Android release signing configuration; missing environment variables: " +
                    missing.joinToString(", "),
            )
        }
    }
}

internal fun Project.configureReleaseSigning(android: ApplicationExtension) {
    when (val config = resolveReleaseSigning(providers)) {
        ReleaseSigningConfig.Unsigned -> Unit
        is ReleaseSigningConfig.Complete -> applyReleaseSigning(android, config)
        is ReleaseSigningConfig.Incomplete -> failReleaseTasksOnIncompleteSigning(config.missingVariables)
    }
}

private fun resolveReleaseSigning(providers: ProviderFactory): ReleaseSigningConfig {
    val keystoreFile = providers.nonBlankEnv(ANDROID_KEYSTORE_FILE_ENV)
    val keystorePassword = providers.nonBlankEnv(ANDROID_KEYSTORE_PASSWORD_ENV)
    val keyAlias = providers.nonBlankEnv(ANDROID_KEY_ALIAS_ENV)
    val keyPassword = providers.nonBlankEnv(ANDROID_KEY_PASSWORD_ENV)

    val entries = listOf(
        ANDROID_KEYSTORE_FILE_ENV to keystoreFile,
        ANDROID_KEYSTORE_PASSWORD_ENV to keystorePassword,
        ANDROID_KEY_ALIAS_ENV to keyAlias,
        ANDROID_KEY_PASSWORD_ENV to keyPassword,
    )
    val missing = entries.mapNotNull { (name, value) -> name.takeIf { value == null } }

    return when (missing.size) {
        0 -> ReleaseSigningConfig.Complete(
            keystoreFile = checkNotNull(keystoreFile),
            keystorePassword = checkNotNull(keystorePassword),
            keyAlias = checkNotNull(keyAlias),
            keyPassword = checkNotNull(keyPassword),
        )
        entries.size -> ReleaseSigningConfig.Unsigned
        else -> ReleaseSigningConfig.Incomplete(missing)
    }
}

private fun ProviderFactory.nonBlankEnv(name: String): String? =
    environmentVariable(name).orNull?.takeIf { it.isNotBlank() }

private fun Project.applyReleaseSigning(
    android: ApplicationExtension,
    config: ReleaseSigningConfig.Complete,
) {
    val releaseSigning = android.signingConfigs.create(RELEASE_SIGNING_CONFIG_NAME) {
        storeFile = file(config.keystoreFile)
        storePassword = config.keystorePassword
        keyAlias = config.keyAlias
        keyPassword = config.keyPassword
    }
    android.buildTypes.named(RELEASE_SIGNING_CONFIG_NAME) {
        signingConfig = releaseSigning
    }
}

private fun Project.failReleaseTasksOnIncompleteSigning(missing: List<String>) {
    val verify = tasks.register<VerifyReleaseSigningTask>("verifyReleaseSigning") {
        missingVariables.set(missing)
    }
    val androidComponents = extensions.getByType<ApplicationAndroidComponentsExtension>()
    androidComponents.onVariants(androidComponents.selector().withBuildType(RELEASE_SIGNING_CONFIG_NAME)) { variant ->
        variant.lifecycleTasks.registerPreBuild(verify)
    }
}
