import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import com.android.build.api.variant.AndroidComponentsExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.KotlinMultiplatformAndroidComponentsExtension
import dev.detekt.gradle.Detekt
import dev.marzahn.conventions.gradle.AFFECTED_CHECK_PLUGIN
import dev.marzahn.conventions.gradle.CONVENTIONS_GROUP
import dev.marzahn.conventions.gradle.CONVENTIONS_VERSION
import dev.marzahn.conventions.gradle.FAST_CHECK_TASK
import dev.marzahn.conventions.gradle.NON_DEBUG_DETEKT_TASK
import dev.marzahn.conventions.gradle.UNTYPED_DETEKT_TASK
import dev.marzahn.conventions.gradle.checkApiLevels
import dev.marzahn.conventions.gradle.configureKmpDetekt
import dev.marzahn.conventions.gradle.deferNonDebugDetektTasks
import dev.marzahn.conventions.gradle.detektTaskName
import dev.marzahn.conventions.gradle.detektTaskOf
import dev.marzahn.conventions.gradle.isTypedDetektTask
import dev.marzahn.conventions.gradle.registerChangedDetekt
import dev.marzahn.conventions.gradle.registerCopyPasteCheck
import dev.marzahn.conventions.gradle.registerSharedDetektConfig
import dev.marzahn.conventions.gradle.registerSourceRootsConfig
import dev.marzahn.conventions.gradle.removeFromCheck
import dev.marzahn.conventions.gradle.skipSourcesUnder
import org.gradle.language.base.plugins.LifecycleBasePlugin
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

plugins {
    id("dev.detekt")
}

private val sharedDetektConfig = registerSharedDetektConfig()

detekt {
    buildUponDefaultConfig.convention(true)
    config.setFrom(sharedDetektConfig, registerSourceRootsConfig(basePath), config.from.toList())
}

dependencies {
    detektPlugins("$CONVENTIONS_GROUP:rules:$CONVENTIONS_VERSION")
}

private val typedDetektTasks = tasks.withType<Detekt>().named { isTypedDetektTask(it) }

typedDetektTasks.configureEach {
    skipSourcesUnder(layout.buildDirectory)
}

removeFromCheck(UNTYPED_DETEKT_TASK)
private val copyPasteCheck = registerCopyPasteCheck()
private val nonDebugDetektTaskNames = mutableSetOf<String>()
private val checkedDetektTasks = typedDetektTasks.named { it !in nonDebugDetektTaskNames }

tasks.named { it == LifecycleBasePlugin.CHECK_TASK_NAME || it == FAST_CHECK_TASK }.configureEach {
    dependsOn(checkedDetektTasks, copyPasteCheck)
}

rootProject.pluginManager.withPlugin(AFFECTED_CHECK_PLUGIN) {
    registerChangedDetekt(checkedDetektTasks, sharedDetektConfig)
}

tasks.register(NON_DEBUG_DETEKT_TASK) {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Runs typed detekt on non-debug variants and device tests."
    dependsOn(typedDetektTasks.named { it in nonDebugDetektTaskNames })
}

listOf("com.android.application", "com.android.library", "com.android.test").forEach { androidPlugin ->
    pluginManager.withPlugin(androidPlugin) {
        val androidComponents = extensions.getByType(AndroidComponentsExtension::class.java)
        deferNonDebugDetektTasks(androidComponents, nonDebugDetektTaskNames, ::detektTaskName)
    }
}

pluginManager.withPlugin("com.android.application") {
    checkApiLevels(extensions.getByType<ApplicationAndroidComponentsExtension>(), ::detektTaskName)
}

pluginManager.withPlugin("com.android.kotlin.multiplatform.library") {
    val androidComponents = extensions.getByType<KotlinMultiplatformAndroidComponentsExtension>()
    val detektTaskOf: (String) -> String = { componentName ->
        the<KotlinMultiplatformExtension>().targets.withType<KotlinMultiplatformAndroidLibraryTarget>().single()
            .detektTaskOf(componentName)
    }
    checkApiLevels(androidComponents, detektTaskOf)
    deferNonDebugDetektTasks(androidComponents, nonDebugDetektTaskNames, detektTaskOf)
}

pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
    configureKmpDetekt(the<KotlinMultiplatformExtension>(), detekt)
}
