package dev.marzahn.conventions.gradle

import com.android.build.api.variant.AndroidComponentsExtension
import com.android.build.api.variant.DeviceTest
import com.android.build.api.variant.KotlinMultiplatformAndroidVariant
import com.android.build.api.variant.TestVariant
import com.android.build.api.variant.Variant

internal const val NON_DEBUG_DETEKT_TASK = "detektNonDebug"

private const val DEBUG_BUILD_TYPE = "debug"

internal fun deferNonDebugDetektTasks(
    androidComponents: AndroidComponentsExtension<*, *, *>,
    nonDebugTasks: MutableSet<String>,
    detektTaskOf: (componentName: String) -> String,
) {
    androidComponents.onVariants { variant ->
        val deferred = if (variant.isChecked()) {
            variant.nestedComponents.filterIsInstance<DeviceTest>()
        } else {
            variant.components
        }
        deferred.mapTo(nonDebugTasks) { detektTaskOf(it.name) }
    }
}

private fun Variant.isChecked(): Boolean = when (this) {
    is TestVariant -> false
    is KotlinMultiplatformAndroidVariant -> true
    else -> buildType == DEBUG_BUILD_TYPE
}
