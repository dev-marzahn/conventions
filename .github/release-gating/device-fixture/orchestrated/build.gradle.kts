plugins {
    alias(conventions.plugins.android.application)
}

android {
    namespace = "dev.marzahn.conventions.orchestratedfixture"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    testOptions {
        execution = "ANDROIDX_TEST_ORCHESTRATOR"
    }

    flavorDimensions += "fault"
    productFlavors {
        listOf("startupCrash", "cutOffBetweenTests", "processEndsBeforeTest", "hangOutsideTest").forEach { fault ->
            create(fault) {
                dimension = "fault"
            }
        }
    }
}

dependencies {
    androidTestImplementation(conventions.androidx.test.ext.junit)
    androidTestImplementation(conventions.androidx.test.runner)
    androidTestUtil("androidx.test:orchestrator:1.6.1")
}
