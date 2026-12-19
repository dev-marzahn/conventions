pluginManagement {
    includeBuild("build-logic")
}

dependencyResolutionManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
    }
    versionCatalogs {
        create("conventions") {
            from(files("catalog/conventions.versions.toml"))
        }
    }
}

rootProject.name = "conventions"
include("catalog", "plugins", "rules", "testing", "keeping-up")
