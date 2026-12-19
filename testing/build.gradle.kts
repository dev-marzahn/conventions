plugins {
    `java-library`
    id("licensed-publishing")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

publishing {
    publications {
        create<MavenPublication>("testing") {
            from(components["java"])
        }
    }
}
