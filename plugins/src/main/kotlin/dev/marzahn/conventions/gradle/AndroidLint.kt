package dev.marzahn.conventions.gradle

import com.android.build.api.dsl.Lint
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.Project
import org.gradle.kotlin.dsl.getByType

internal const val LINT_TASK = "lint"

private val VERSION_UPDATE_CHECKS = setOf(
    "AndroidGradlePluginVersion",
    "GradleDependency",
    "NewerVersionAvailable",
)

internal fun Lint.failOnWarningsInShippedCode() {
    ignoreTestSources = true
    warningsAsErrors = true
    abortOnError = true
    disable += VERSION_UPDATE_CHECKS
}

internal fun Project.lintBeforeReleasePackaging() {
    val androidComponents = extensions.getByType<ApplicationAndroidComponentsExtension>()
    androidComponents.onVariants(androidComponents.selector().withBuildType(RELEASE_BUILD_TYPE)) { variant ->
        val suffix = variant.name.replaceFirstChar { it.uppercase() }
        val packaging = setOf("package$suffix", "package${suffix}Bundle", "bundle$suffix")
        tasks.named { it in packaging }.configureEach {
            dependsOn("$LINT_TASK$suffix")
        }
    }
}

internal fun Project.disableJvmLint() {
    tasks.named { it.startsWith(LINT_TASK) && "Jvm" in it }.configureEach {
        enabled = false
    }
}
