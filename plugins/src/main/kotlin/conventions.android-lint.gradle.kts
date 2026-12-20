import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import dev.marzahn.conventions.gradle.LINT_TASK
import dev.marzahn.conventions.gradle.disableJvmLint
import dev.marzahn.conventions.gradle.failOnWarningsInShippedCode
import dev.marzahn.conventions.gradle.lintBeforeReleasePackaging
import dev.marzahn.conventions.gradle.removeFromCheck
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

pluginManager.withPlugin("com.android.application") {
    extensions.configure<ApplicationExtension> {
        lint {
            failOnWarningsInShippedCode()
            checkReleaseBuilds = false
        }
    }
    lintBeforeReleasePackaging()
    removeFromCheck(LINT_TASK)
}

pluginManager.withPlugin("com.android.kotlin.multiplatform.library") {
    pluginManager.apply("com.android.lint")
    extensions.getByType<KotlinMultiplatformExtension>().targets
        .withType<KotlinMultiplatformAndroidLibraryTarget>()
        .configureEach {
            lint {
                failOnWarningsInShippedCode()
            }
        }
    disableJvmLint()
    removeFromCheck(LINT_TASK)
}
