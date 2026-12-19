val conventionsVersion = providers.gradleProperty("conventionsVersion").orNull
    ?: error("Pass the catalog version to import: run :catalog:check from the repo root, or -PconventionsVersion=<version>.")

dependencyResolutionManagement {
    repositories {
        mavenLocal {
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
