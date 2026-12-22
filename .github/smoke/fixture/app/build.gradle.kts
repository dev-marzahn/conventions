plugins {
    id("conventions.android-app")
    id("conventions.android-smoke")
}

android {
    namespace = "dev.marzahn.conventions.smokefixture"

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        val channel = providers.gradleProperty("conventionsChannel").orNull
        val crashingChannel = providers.gradleProperty("crashingChannel").get()
        buildConfigField("boolean", "CRASHES_AT_START", "${channel == crashingChannel}")
    }
}
