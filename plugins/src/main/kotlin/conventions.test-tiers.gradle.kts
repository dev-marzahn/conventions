import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.KotlinMultiplatformAndroidComponentsExtension
import dev.marzahn.conventions.gradle.TestTiersExtension
import dev.marzahn.conventions.gradle.UnitTests
import dev.marzahn.conventions.gradle.addHostTestsToHeavyTier
import dev.marzahn.conventions.gradle.registerTestTiers
import dev.marzahn.conventions.testing.DEFAULT_FAST_TEST_LIMIT_SECONDS
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import org.jetbrains.kotlin.gradle.plugin.KotlinTarget
import org.jetbrains.kotlin.gradle.targets.jvm.KotlinJvmTarget

extensions.create<TestTiersExtension>("testTiers").fastTestLimitSeconds.convention(DEFAULT_FAST_TEST_LIMIT_SECONDS)

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
    val testSources = extensions.getByType<SourceSetContainer>().getByName(SourceSet.TEST_SOURCE_SET_NAME)
    registerTestTiers(
        UnitTests(
            testTask = JavaPlugin.TEST_TASK_NAME,
            implementationConfiguration = testSources.implementationConfigurationName,
            runtimeOnlyConfiguration = testSources.runtimeOnlyConfigurationName,
            compileTasks = provider { setOf(JavaPlugin.CLASSES_TASK_NAME) },
        ),
    )
}

pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
    val targets = extensions.getByType<KotlinMultiplatformExtension>().targets
    val jvmTargets = targets.withType<KotlinJvmTarget>()
    jvmTargets.configureEach {
        if (jvmTargets.size > 1) {
            throw GradleException(
                "conventions.test-tiers runs the unit tests of one JVM target, and ${project.displayName} has " +
                    "${jvmTargets.names.joinToString()}; keep one JVM target or leave the plugin out of this module.",
            )
        }
        val testSources = compilations.getByName(KotlinCompilation.TEST_COMPILATION_NAME).defaultSourceSet
        registerTestTiers(
            UnitTests(
                testTask = "${name}Test",
                implementationConfiguration = testSources.implementationConfigurationName,
                runtimeOnlyConfiguration = testSources.runtimeOnlyConfigurationName,
                compileTasks = provider { targets.mainCompileTasks() },
            ),
        )
        pluginManager.withPlugin("com.android.kotlin.multiplatform.library") {
            project.extensions.getByType<KotlinMultiplatformAndroidComponentsExtension>().onVariants { variant ->
                addHostTestsToHeavyTier(variant)
            }
        }
    }
}

fun Iterable<KotlinTarget>.mainCompileTasks(): Set<String> =
    filter { it.platformType != KotlinPlatformType.common }
        .mapTo(mutableSetOf()) { target ->
            target.compilations.getByName(KotlinCompilation.MAIN_COMPILATION_NAME).compileKotlinTaskName
        }

pluginManager.withPlugin("com.android.application") {
    val testSources = extensions.getByType<ApplicationExtension>().sourceSets.getByName(SourceSet.TEST_SOURCE_SET_NAME)
    registerTestTiers(
        UnitTests(
            testTask = "testDebugUnitTest",
            implementationConfiguration = testSources.implementationConfigurationName,
            runtimeOnlyConfiguration = testSources.runtimeOnlyConfigurationName,
            compileTasks = provider { setOf("compileDebugKotlin") },
        ),
    )
    extensions.getByType<ApplicationAndroidComponentsExtension>().onVariants { variant ->
        if (variant.name != "debug") {
            addHostTestsToHeavyTier(variant)
        }
    }
}
