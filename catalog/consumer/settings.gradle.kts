val conventionsVersion = providers.gradleProperty("conventionsVersion").orNull
    ?: error("Pass the catalog version to import: run :catalog:check from the repo root, or -PconventionsVersion=<version>.")
val conventionsRepository = providers.gradleProperty("conventionsRepository").orNull
    ?: error("Pass the repository that holds the catalog: run :catalog:check from the repo root, or -PconventionsRepository=<url>.")

dependencyResolutionManagement {
    repositories {
        maven(conventionsRepository) {
            content { includeGroup("com.github.dev-marzahn.conventions") }
        }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    versionCatalogs {
        create("conventions") {
            from("com.github.dev-marzahn.conventions:catalog:$conventionsVersion")
        }
    }
}

rootProject.name = "consumer"
