import org.gradle.process.CommandLineArgumentProvider
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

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
    coreLibrariesVersion = "2.4.0"
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        languageVersion = KotlinVersion.KOTLIN_2_4
        apiVersion = KotlinVersion.KOTLIN_2_4
    }
}

val junitConsole = configurations.dependencyScope("junitConsole")
val junitConsoleClasspath = configurations.resolvable("junitConsoleClasspath") { extendsFrom(junitConsole.get()) }

dependencies {
    compileOnly(platform(conventions.junit.bom))
    compileOnly(conventions.junit.platform.launcher)
    compileOnly("org.junit.jupiter:junit-jupiter-api")
    implementation("org.ow2.asm:asm-commons:9.11")
    implementation(libs.snakeyaml.engine)
    testImplementation(platform(conventions.junit.bom))
    testImplementation(conventions.junit.platform.launcher)
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.junit.vintage:junit-vintage-engine")
    testImplementation(kotlin("test-junit"))
    testImplementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:${conventions.versions.kotlin.get()}")
    junitConsole(libs.junit.console)
}

tasks.test {
    useJUnitPlatform()
    exclude("**/sample/**")
    val console = junitConsoleClasspath.get().incoming.files
    val testingAsPublished = files(tasks.jar, configurations.runtimeClasspath)
    inputs.files(console, testingAsPublished).withNormalizer(ClasspathNormalizer::class)
    jvmArgumentProviders.add(
        CommandLineArgumentProvider {
            listOf("-Dtest.junitConsole=${console.asPath}", "-Dtest.testingClassPath=${testingAsPublished.asPath}")
        },
    )
}

publishing {
    publications {
        create<MavenPublication>("testing") {
            from(components["java"])
        }
    }
}
