import dev.marzahn.conventions.buildlogic.CheckPomLicense

plugins {
    base
    `maven-publish`
}

private val spdxLicense = "GPL-3.0-only"

publishing.publications.withType<MavenPublication>().configureEach {
    pom {
        licenses {
            license {
                name = spdxLicense
                url = "https://spdx.org/licenses/$spdxLicense.html"
                distribution = "repo"
            }
        }
    }
}

val checkPomLicense = tasks.register<CheckPomLicense>("checkPomLicense") {
    description = "Checks that every POM this project publishes declares $spdxLicense and no other license."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    license.set(spdxLicense)
    poms.from(tasks.withType<GenerateMavenPom>())
}

tasks.check {
    dependsOn(checkPomLicense)
}
