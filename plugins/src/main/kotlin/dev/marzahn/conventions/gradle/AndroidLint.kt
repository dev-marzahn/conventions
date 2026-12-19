package dev.marzahn.conventions.gradle

import com.android.build.api.dsl.Lint
import org.gradle.api.Project

internal const val LINT_TASK = "lint"

internal fun Lint.failOnWarningsInShippedCode() {
    ignoreTestSources = true
    warningsAsErrors = true
    abortOnError = true
}

internal fun Project.disableJvmLint() {
    tasks.named { it.startsWith(LINT_TASK) && "Jvm" in it }.configureEach {
        enabled = false
    }
}
