import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    id("licensed-publishing")
    alias(libs.plugins.detekt)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions.jvmTarget = JvmTarget.JVM_17
}

dependencies {
    compileOnly("dev.detekt:detekt-api:${libs.versions.detekt.get()}")
    compileOnly("org.jetbrains.kotlin:kotlin-analysis-api-implementation:${libs.versions.kotlin.get()}") {
        isTransitive = false
    }
    compileOnly("org.jetbrains.kotlin:kotlin-analysis-api-platform-interface:${libs.versions.kotlin.get()}") {
        isTransitive = false
    }
    testImplementation("dev.detekt:detekt-test:${libs.versions.detekt.get()}")
    testImplementation("dev.detekt:detekt-tooling:${libs.versions.detekt.get()}")
    testRuntimeOnly("dev.detekt:detekt-cli:${libs.versions.detekt.get()}")
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.assertj)
    testImplementation(libs.truth)
    testImplementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.ktor.client.core)
}

tasks.test {
    val sharedConfig = rootProject.file("plugins/src/main/resources/dev/marzahn/conventions/gradle/detekt.yml")
    inputs.file(sharedConfig)
    systemProperty("conventions.sharedConfig", sharedConfig.path)
}

publishing {
    publications {
        create<MavenPublication>("rules") {
            from(components["java"])
        }
    }
}
