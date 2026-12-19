plugins {
    alias(conventions.plugins.android.application)
}

android {
    namespace = "dev.marzahn.conventions.devicefixture"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    flavorDimensions += "outcome"
    productFlavors {
        create("passing") {
            dimension = "outcome"
            testInstrumentationRunnerArguments["outcome"] = "pass"
        }
        create("failing") {
            dimension = "outcome"
            testInstrumentationRunnerArguments["outcome"] = "fail"
        }
    }
}

dependencies {
    androidTestImplementation(conventions.androidx.test.ext.junit)
    androidTestImplementation(conventions.androidx.test.runner)
}
