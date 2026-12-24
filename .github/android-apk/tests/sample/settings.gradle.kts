pluginManagement {
    includeBuild("../../../..")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
    versionCatalogs {
        create("conventions") {
            from(files("../../../../catalog/conventions.versions.toml"))
        }
    }
}

rootProject.name = "android-apk-sample"

includeBuild("../../../..")

include(":plain", ":split")
