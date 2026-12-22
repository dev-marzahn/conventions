pluginManagement {
    includeBuild("../../..")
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

rootProject.name = "smoke-fixture"

include(":app", ":walk")
