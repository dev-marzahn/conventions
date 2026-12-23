plugins {
    `java-library`
    id("licensed-publishing")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    compileOnly(platform(conventions.junit.bom))
    compileOnly(conventions.junit.platform.launcher)
    compileOnly("org.junit.jupiter:junit-jupiter-api")
    testImplementation(platform(conventions.junit.bom))
    testImplementation(conventions.junit.platform.launcher)
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.junit.vintage:junit-vintage-engine")
}

tasks.test {
    useJUnitPlatform()
    exclude("**/sample/**")
}

publishing {
    publications {
        create<MavenPublication>("testing") {
            from(components["java"])
        }
    }
}
