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

includeBuild("../../..")

include(
    ":healthy",
    ":r8-break",
    ":new-api",
    ":lint-warning",
    ":release-only-finding",
    ":missing-variable",
    ":unsigned",
)
