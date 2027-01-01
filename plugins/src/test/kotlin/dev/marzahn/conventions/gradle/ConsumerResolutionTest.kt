package dev.marzahn.conventions.gradle

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

@Category(SampleBuilds::class)
class ConsumerResolutionTest {
    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun `consumer resolves catalog, plugins and rules from Pages with JitPack unreachable and trusts other groups`() {
        LocalMavenRepoServer(dir.newFolder("pages"), "/maven", signer).use { pages ->
            pages.stageVersion(CONVENTIONS_VERSION)
            val sample = consumerBuild(
                projectDir = dir.newFolder("consumer"),
                version = CONVENTIONS_VERSION,
                pagesUrl = pages.url,
                jitpackUrl = LocalMavenRepoServer.UNREACHABLE_URL,
            )

            sample.run("check")

            val paths = pages.requestedPaths
            assertFetched(paths, "catalog-$CONVENTIONS_VERSION.toml", "Pages")
            assertFetched(paths, "plugins-$CONVENTIONS_VERSION.jar", "Pages")
            assertFetched(paths, "rules-$CONVENTIONS_VERSION.jar", "Pages")
            assertFetched(paths, "testing-$CONVENTIONS_VERSION.jar", "Pages")
        }
    }

    @Test
    fun `consumer fails naming catalog when catalog artifact is changed or unsigned`() {
        assertTamperedAndUnsignedFail(
            module = "catalog",
            extension = "toml",
            task = "help",
        )
    }

    @Test
    fun `consumer fails naming plugins when plugins artifact is changed or unsigned`() {
        assertTamperedAndUnsignedFail(
            module = "plugins",
            extension = "jar",
            task = "help",
        )
    }

    @Test
    fun `consumer fails naming rules when rules artifact is changed or unsigned`() {
        assertTamperedAndUnsignedFail(
            module = "rules",
            extension = "jar",
            task = "detektMain",
        )
    }

    @Test
    fun `consumer bumped to a newer conventions version by version string alone still builds`() {
        val oldVersion = "101.0.1"
        val newVersion = "101.0.2"
        LocalMavenRepoServer(dir.newFolder("pages"), "/maven", signer).use { pages ->
            pages.stageVersion(CONVENTIONS_VERSION)
            pages.stageVersion(CONVENTIONS_VERSION, oldVersion)
            pages.stageVersion(CONVENTIONS_VERSION, newVersion)
            val projectDir = dir.newFolder("consumer")
            val sample = consumerBuild(
                projectDir = projectDir,
                version = oldVersion,
                pagesUrl = pages.url,
                jitpackUrl = LocalMavenRepoServer.UNREACHABLE_URL,
            )

            sample.run("check")
            pages.clearRequests()

            val updatedSettings = sample.read("settings.gradle.kts").replace(oldVersion, newVersion)
            sample.write("settings.gradle.kts", updatedSettings)

            sample.run("check")

            val paths = pages.requestedPaths
            assertFetched(paths, "catalog-$newVersion.toml", "Pages")
            assertFetched(paths, "plugins-$newVersion.jar", "Pages")
        }
    }

    @Test
    fun `consumer resolves from unsigned JitPack repo only with explicit opt-in and verification off`() {
        LocalMavenRepoServer(dir.newFolder("jitpack"), "", signer = null).use { jitpack ->
            jitpack.stageVersion(CONVENTIONS_VERSION)
            val sample = consumerBuild(
                projectDir = dir.newFolder("consumer"),
                version = CONVENTIONS_VERSION,
                pagesUrl = LocalMavenRepoServer.UNREACHABLE_URL,
                jitpackUrl = jitpack.url,
            )

            val withoutFlag = sample.runAndFail("help", "-PconventionsRepo=jitpack")
            assertContains(withoutFlag.output, "Dependency verification failed")

            sample.run("check", "-PconventionsRepo=jitpack", "--dependency-verification=off")

            val paths = jitpack.requestedPaths
            assertFetched(paths, "catalog-$CONVENTIONS_VERSION.toml", "JitPack")
            assertFetched(paths, "plugins-$CONVENTIONS_VERSION.jar", "JitPack")
            assertFetched(paths, "rules-$CONVENTIONS_VERSION.jar", "JitPack")
        }
    }

    private fun assertFetched(paths: List<String>, fileName: String, repoName: String) {
        assertTrue(paths.any { it.endsWith("/$fileName") }, "$fileName not fetched from $repoName: $paths")
    }

    private fun assertTamperedAndUnsignedFail(module: String, extension: String, task: String) {
        assertCorruptedArtifactFails(module, task, "tampered") {
            it.tamperArtifact(module, CONVENTIONS_VERSION, extension)
        }
        assertCorruptedArtifactFails(module, task, "unsigned") {
            it.deleteSignature(module, CONVENTIONS_VERSION, extension)
        }
    }

    private fun assertCorruptedArtifactFails(
        module: String,
        task: String,
        label: String,
        corrupt: (LocalMavenRepoServer) -> Unit,
    ) {
        LocalMavenRepoServer(dir.newFolder("$module-$label-pages"), "/maven", signer).use { pages ->
            pages.stageVersion(CONVENTIONS_VERSION)
            corrupt(pages)
            val sample = consumerBuild(
                projectDir = dir.newFolder("$module-$label-consumer"),
                version = CONVENTIONS_VERSION,
                pagesUrl = pages.url,
                jitpackUrl = LocalMavenRepoServer.UNREACHABLE_URL,
            )

            val output = sample.runAndFail(task).output

            assertContains(output, "Dependency verification failed")
            assertContains(output, "$CONVENTIONS_GROUP:$module:$CONVENTIONS_VERSION")
        }
    }

    private fun consumerBuild(
        projectDir: File,
        version: String,
        pagesUrl: String,
        jitpackUrl: String,
    ): SampleBuild =
        SampleBuild.withScripts(
            dir = projectDir,
            settingsScript = consumerSettings(version, pagesUrl, jitpackUrl),
            buildScript = """
                plugins {
                    id("conventions.kotlin-jvm")
                }

                dependencies {
                    implementation(conventions.kotlinx.coroutines.core)
                }
            """,
        ).apply {
            write("gradle/verification-metadata.xml", verificationMetadata(signer.fingerprint))
            write("gradle/verification-keyring.keys", signer.armoredPublicKey)
            writeKotlinClass("src/main/kotlin", "Sample")
        }

    private fun consumerSettings(version: String, pagesUrl: String, jitpackUrl: String): String =
        """
        pluginManagement {
            repositories {
                exclusiveContent {
                    forRepository {
                        maven(
                            if (providers.gradleProperty("conventionsRepo").orNull == "jitpack") {
                                "$jitpackUrl"
                            } else {
                                "$pagesUrl"
                            },
                        ) {
                            isAllowInsecureProtocol = true
                        }
                    }
                    filter { includeGroup("$CONVENTIONS_GROUP") }
                }
                google()
                mavenCentral()
                gradlePluginPortal()
            }
            resolutionStrategy {
                eachPlugin {
                    if (requested.id.namespace == "conventions") {
                        useModule("$CONVENTIONS_GROUP:plugins:$version")
                    }
                }
            }
        }

        dependencyResolutionManagement {
            repositories {
                google()
                mavenCentral()
                exclusiveContent {
                    forRepository {
                        maven(
                            if (providers.gradleProperty("conventionsRepo").orNull == "jitpack") {
                                "$jitpackUrl"
                            } else {
                                "$pagesUrl"
                            },
                        ) {
                            isAllowInsecureProtocol = true
                        }
                    }
                    filter { includeGroup("$CONVENTIONS_GROUP") }
                }
            }
            versionCatalogs {
                create("conventions") {
                    from("$CONVENTIONS_GROUP:catalog:$version")
                }
            }
        }

        rootProject.name = "sample"
        """

    private fun verificationMetadata(fingerprint: String): String {
        val escapedGroup = CONVENTIONS_GROUP.replace(".", "\\.")
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <verification-metadata xmlns="https://schema.gradle.org/dependency-verification"
                                   xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                                   xsi:schemaLocation="https://schema.gradle.org/dependency-verification https://schema.gradle.org/dependency-verification/dependency-verification-1.3.xsd">
               <configuration>
                  <verify-metadata>true</verify-metadata>
                  <verify-signatures>true</verify-signatures>
                  <key-servers enabled="false"/>
                  <trusted-artifacts>
                     <trust group="^(?!$escapedGroup${'$'}).*${'$'}" regex="true"
                            reason="Verify only dev-marzahn conventions"/>
                  </trusted-artifacts>
                  <trusted-keys>
                     <trusted-key id="$fingerprint" group="$CONVENTIONS_GROUP"/>
                  </trusted-keys>
               </configuration>
            </verification-metadata>
        """
    }

    private companion object {
        val signer: TestPgpSigner = TestPgpSigner.generate()
    }
}
