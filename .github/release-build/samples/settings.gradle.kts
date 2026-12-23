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

rootProject.name = "release-build-samples"

include(":healthy", ":r8-break", ":new-api", ":lint-warning", ":missing-variable", ":unsigned")
