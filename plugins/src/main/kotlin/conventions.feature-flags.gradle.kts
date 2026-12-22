import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import dev.marzahn.conventions.gradle.Channel
import dev.marzahn.conventions.gradle.GenerateFeatures
import dev.marzahn.conventions.gradle.capitalized
import dev.marzahn.conventions.gradle.conventionsChannel
import dev.marzahn.conventions.gradle.registerFeatures
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinSourceSet

private val channel = conventionsChannel()

pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
    val features = registerFeatures("generateFeatures", channel)
    the<KotlinJvmProjectExtension>().sourceSets.named(SourceSet.MAIN_SOURCE_SET_NAME) { kotlin.srcDir(features) }
}

pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
    val features = registerFeatures("generateFeatures", channel)
    the<KotlinMultiplatformExtension>().sourceSets.named(KotlinSourceSet.COMMON_MAIN_SOURCE_SET_NAME) {
        kotlin.srcDir(features)
    }
}

pluginManager.withPlugin("com.android.application") {
    the<ApplicationAndroidComponentsExtension>().onVariants { variant ->
        val variantChannel = if (variant.buildType == "debug") channel.map { Channel.DEBUG } else channel
        val features = registerFeatures("generate${variant.name.capitalized()}Features", variantChannel)
        val kotlinSources = checkNotNull(variant.sources.kotlin) { "The variant ${variant.name} compiles no Kotlin." }
        kotlinSources.addGeneratedSourceDirectory(features, GenerateFeatures::outputDirectory)
    }
}
