import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.KotlinMultiplatformAndroidComponentsExtension
import dev.detekt.gradle.Detekt
import dev.marzahn.conventions.gradle.CONVENTIONS_GROUP
import dev.marzahn.conventions.gradle.CONVENTIONS_VERSION
import dev.marzahn.conventions.gradle.FAST_CHECK_TASK
import dev.marzahn.conventions.gradle.UNTYPED_DETEKT_TASK
import dev.marzahn.conventions.gradle.applicationDetektTask
import dev.marzahn.conventions.gradle.checkApiLevels
import dev.marzahn.conventions.gradle.isTypedDetektTask
import dev.marzahn.conventions.gradle.detektTaskOf
import dev.marzahn.conventions.gradle.registerSharedDetektConfig
import dev.marzahn.conventions.gradle.removeFromCheck
import org.gradle.language.base.plugins.LifecycleBasePlugin
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

plugins {
    id("dev.detekt")
}

detekt {
    buildUponDefaultConfig = true
    parallel = true
    config.setFrom(registerSharedDetektConfig())
}

dependencies {
    detektPlugins("$CONVENTIONS_GROUP:rules:$CONVENTIONS_VERSION")
}

private val typedDetektTasks = tasks.withType<Detekt>().named { isTypedDetektTask(it) }

removeFromCheck(UNTYPED_DETEKT_TASK)

tasks.named { it == LifecycleBasePlugin.CHECK_TASK_NAME || it == FAST_CHECK_TASK }.configureEach {
    dependsOn(typedDetektTasks)
}

pluginManager.withPlugin("com.android.application") {
    checkApiLevels(extensions.getByType<ApplicationAndroidComponentsExtension>(), ::applicationDetektTask)
}

pluginManager.withPlugin("com.android.kotlin.multiplatform.library") {
    checkApiLevels(extensions.getByType<KotlinMultiplatformAndroidComponentsExtension>()) { componentName ->
        the<KotlinMultiplatformExtension>().targets.withType<KotlinMultiplatformAndroidLibraryTarget>().single()
            .detektTaskOf(componentName)
    }
}
