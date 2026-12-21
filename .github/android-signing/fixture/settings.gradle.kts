pluginManagement {
    val conventionsVersion = providers.gradleProperty("conventionsVersion").getOrElse("dev")
    repositories {
        mavenLocal {
            content { includeGroup("com.github.dev-marzahn.conventions") }
        }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        id("conventions.android-app") version conventionsVersion
    }
    resolutionStrategy {
        eachPlugin {
            if (requested.id.namespace == "conventions") {
                useModule("com.github.dev-marzahn.conventions:plugins:$conventionsVersion")
            }
        }
    }
}

dependencyResolutionManagement {
    val conventionsVersion = providers.gradleProperty("conventionsVersion").getOrElse("dev")
    repositories {
        mavenLocal {
            content { includeGroup("com.github.dev-marzahn.conventions") }
        }
        google()
        mavenCentral()
    }
    versionCatalogs {
        create("conventions") {
            from("com.github.dev-marzahn.conventions:catalog:$conventionsVersion")
        }
    }
}

rootProject.name = "signing-fixture"
include(":app")
