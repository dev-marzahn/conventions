pluginManagement {
    includeBuild("conventions")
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
            from(files("conventions/catalog/conventions.versions.toml"))
        }
    }
}

rootProject.name = "conventions-sandbox"

includeBuild("conventions")

include(":androidApp")
