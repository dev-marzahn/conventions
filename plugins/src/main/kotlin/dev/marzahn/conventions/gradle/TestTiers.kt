package dev.marzahn.conventions.gradle

import java.util.concurrent.Callable
import org.gradle.api.Project
import org.gradle.api.file.FileCollection
import org.gradle.api.plugins.JavaBasePlugin
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.junitplatform.JUnitPlatformOptions
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register

internal const val HEAVY_TAG = "heavy"
internal const val FAST_CHECK_TASK = "fastCheck"

internal class UnitTests(
    val testTask: String,
    val implementationConfiguration: String,
    val runtimeOnlyConfiguration: String,
    val compileTasks: Provider<Set<String>>,
)

internal fun Project.registerTestTiers(unitTests: UnitTests) {
    addJUnitPlatform(unitTests)
    val fastTest = registerTierTest(
        unitTests,
        name = "fastTest",
        description = "Runs the unit tests not tagged \"$HEAVY_TAG\".",
    ) { excludeTags(HEAVY_TAG) }
    registerTierTest(
        unitTests,
        name = "heavyTest",
        description = "Runs the unit tests tagged \"$HEAVY_TAG\".",
    ) { includeTags(HEAVY_TAG) }
    tasks.register(FAST_CHECK_TASK) {
        group = JavaBasePlugin.VERIFICATION_GROUP
        description = "Runs the fast checks: compiles every target and runs the unit tests not tagged \"$HEAVY_TAG\"."
        dependsOn(fastTest)
        dependsOn(unitTests.compileTasks.map { names -> names.map { tasks.named(it) } })
    }
}

private fun Project.addJUnitPlatform(unitTests: UnitTests) {
    dependencies.add(unitTests.implementationConfiguration, dependencies.platform("org.junit:junit-bom:$JUNIT_VERSION"))
    dependencies.add(unitTests.implementationConfiguration, "org.jetbrains.kotlin:kotlin-test-junit5")
    dependencies.add(unitTests.runtimeOnlyConfiguration, "org.junit.platform:junit-platform-launcher")
}

private fun Project.registerTierTest(
    unitTests: UnitTests,
    name: String,
    description: String,
    selectTags: JUnitPlatformOptions.() -> Unit,
) = tasks.register<Test>(name) {
    group = JavaBasePlugin.VERIFICATION_GROUP
    this.description = description
    val allTests = tasks.named<Test>(unitTests.testTask)
    testClassesDirs = files(Callable<FileCollection> { allTests.get().testClassesDirs })
    classpath = files(Callable<FileCollection> { allTests.get().classpath })
    useJUnitPlatform { selectTags() }
    filter.isFailOnNoMatchingTests = false
}
