import dev.marzahn.conventions.gradle.DEBUG_BUILD_TYPE
import dev.marzahn.conventions.gradle.RELEASE_BUILD_TYPE
import dev.marzahn.conventions.gradle.SMOKE_BUILD_TYPE
import dev.marzahn.conventions.gradle.failOnWarnings
import dev.marzahn.conventions.gradle.letWalkSeeLaunchableApps
import dev.marzahn.conventions.gradle.registerWalkDetektConfig
import dev.marzahn.conventions.gradle.useSharedLevels

plugins {
    id("com.android.test")
    id("conventions.detekt")
}

android {
    useSharedLevels()

    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        create(SMOKE_BUILD_TYPE) {
            initWith(getByName(DEBUG_BUILD_TYPE))
            matchingFallbacks += RELEASE_BUILD_TYPE
        }
    }

    experimentalProperties["android.experimental.self-instrumenting"] = true
}

androidComponents {
    beforeVariants { it.enable = it.buildType == SMOKE_BUILD_TYPE }
    onVariants { letWalkSeeLaunchableApps(it) }
}

detekt {
    config.from(registerWalkDetektConfig())
}

kotlin {
    compilerOptions {
        failOnWarnings()
    }
}
