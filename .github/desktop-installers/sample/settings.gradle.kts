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

require(JavaVersion.current() >= JavaVersion.VERSION_24) {
    "The sample needs JDK 24 or newer to write its refused class, but Gradle runs on JDK ${JavaVersion.current()}."
}

rootProject.name = "desktop-installers-sample"

include(":throwing")
project(":throwing").buildFileName = "../build.gradle.kts"

include(":refused-class")
