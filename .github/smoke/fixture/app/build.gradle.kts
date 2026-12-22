plugins {
    id("com.android.application")
}

android {
    namespace = "dev.marzahn.conventions.smokefixture"
    compileSdk = 37

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        minSdk = 26
        targetSdk = 37

        val channel = providers.gradleProperty("conventionsChannel").orNull
        val crashingChannel = providers.gradleProperty("crashingChannel").get()
        buildConfigField("boolean", "CRASHES_AT_START", "${channel == crashingChannel}")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
        create("smoke") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}
