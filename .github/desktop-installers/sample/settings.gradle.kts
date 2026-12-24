pluginManagement {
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
            from(files("../../../catalog/conventions.versions.toml"))
        }
    }
}

rootProject.name = "desktop-installers-sample"

include(":throwing")
project(":throwing").buildFileName = "../build.gradle.kts"
