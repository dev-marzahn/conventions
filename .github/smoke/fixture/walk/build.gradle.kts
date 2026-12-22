plugins {
    id("com.android.test")
}

android {
    namespace = "dev.marzahn.conventions.smokefixture.walk"
    compileSdk = 37
    targetProjectPath = ":app"

    defaultConfig {
        minSdk = 26
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        create("smoke") {
            initWith(getByName("debug"))
        }
    }

    experimentalProperties["android.experimental.self-instrumenting"] = true
}

androidComponents.beforeVariants { it.enable = it.buildType == "smoke" }

dependencies {
    implementation(conventions.androidx.test.ext.junit)
    implementation(conventions.androidx.test.runner)
    implementation("androidx.test.uiautomator:uiautomator:2.4.1")
}
