import org.gradle.api.publish.PublishingExtension
import org.gradle.plugins.signing.SigningExtension

allprojects {
    plugins.withId("maven-publish") {
        val pagesRepoDir = providers.gradleProperty("pagesRepoDir").orNull?.takeIf { it.isNotBlank() }
            ?: error("pagesRepoDir Gradle property is required")
        val signingKey = providers.environmentVariable("PGP_SIGNING_KEY").orNull?.takeIf { it.isNotBlank() }
            ?: error("PGP_SIGNING_KEY environment variable is required")
        val signingPassword = providers.environmentVariable("PGP_SIGNING_PASSWORD").orNull?.takeIf { it.isNotBlank() }
            ?: error("PGP_SIGNING_PASSWORD environment variable is required")

        apply(plugin = "signing")

        val publishing = extensions.getByType(PublishingExtension::class.java)
        publishing.repositories {
            maven {
                name = "pages"
                url = uri(pagesRepoDir)
            }
        }

        val targetPublications = publishing.publications.matching { !it.name.endsWith("PluginMarkerMaven") }

        extensions.configure(SigningExtension::class.java) {
            isRequired = true
            useInMemoryPgpKeys(signingKey, signingPassword)
            sign(targetPublications)
        }

        tasks.register("publishToPagesRepository") {
            dependsOn(
                tasks.matching { task ->
                    task.name.startsWith("publish") &&
                        task.name.endsWith("PublicationToPagesRepository") &&
                        !task.name.endsWith("PluginMarkerMavenPublicationToPagesRepository")
                }
            )
        }
    }
}
