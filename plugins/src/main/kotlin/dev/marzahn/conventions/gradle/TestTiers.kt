package dev.marzahn.conventions.gradle

import com.android.build.api.variant.HasHostTests
import com.android.build.api.variant.HostTestBuilder
import java.util.concurrent.Callable
import org.gradle.api.Project
import org.gradle.api.file.FileCollection
import org.gradle.api.plugins.JavaBasePlugin
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.junitplatform.JUnitPlatformOptions
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.withType

internal const val HEAVY_TAG = "heavy"
internal const val HEAVY_CATEGORY = "dev.marzahn.conventions.testing.Heavy"
internal const val FAST_CHECK_TASK = "fastCheck"

private const val HEAVY_TEST_TASK = "heavyTest"
private const val HEAVY_SELECTION = "tagged \"$HEAVY_TAG\" or in the JUnit 4 category $HEAVY_CATEGORY"

internal class UnitTests(
    val testTask: String,
    val implementationConfiguration: String,
    val runtimeOnlyConfiguration: String,
    val compileTasks: Provider<Set<String>>,
)

internal fun Project.registerTestTiers(unitTests: UnitTests) {
    addJUnitPlatform(unitTests)
    tasks.withType<Test>().named { it == unitTests.testTask }.configureEach { leaveOutHeavyTests() }
    val fastTest = registerTierTest(
        unitTests.testTask,
        name = "fastTest",
        description = "Runs the unit tests not $HEAVY_SELECTION.",
    ) { excludeHeavyTests() }
    registerHeavyTest(unitTests.testTask, name = HEAVY_TEST_TASK)
    tasks.register(FAST_CHECK_TASK) {
        group = JavaBasePlugin.VERIFICATION_GROUP
        description = "Runs the fast checks: compiles every target and runs the unit tests not $HEAVY_SELECTION."
        dependsOn(fastTest)
        dependsOn(unitTests.compileTasks.map { names -> names.map { tasks.named(it) } })
    }
}

internal fun Project.addHostTestsToHeavyTier(variant: HasHostTests) {
    variant.hostTests[HostTestBuilder.UNIT_TEST_TYPE]?.withTestTaskProvider { hostTests ->
        hostTests.configure { leaveOutHeavyTests() }
        val heavyHostTests = registerHeavyTest(hostTests.name, name = "${hostTests.name}Heavy")
        tasks.named(HEAVY_TEST_TASK) { finalizedBy(heavyHostTests) }
    }
}

private fun Test.leaveOutHeavyTests() {
    useJUnitPlatform { excludeHeavyTests() }
}

private fun JUnitPlatformOptions.excludeHeavyTests() {
    excludeTags(HEAVY_TAG, HEAVY_CATEGORY)
}

private fun Project.addJUnitPlatform(unitTests: UnitTests) {
    dependencies.add(unitTests.implementationConfiguration, dependencies.platform("org.junit:junit-bom:$JUNIT_VERSION"))
    dependencies.add(unitTests.implementationConfiguration, "org.jetbrains.kotlin:kotlin-test-junit5")
    dependencies.add(unitTests.implementationConfiguration, "$CONVENTIONS_GROUP:testing:$CONVENTIONS_VERSION")
    dependencies.add(unitTests.runtimeOnlyConfiguration, "org.junit.platform:junit-platform-launcher")
    dependencies.add(unitTests.runtimeOnlyConfiguration, "org.junit.vintage:junit-vintage-engine")
}

private fun Project.registerHeavyTest(plainTestTask: String, name: String) =
    registerTierTest(
        plainTestTask,
        name = name,
        description = "Runs the tests $plainTestTask leaves out: those $HEAVY_SELECTION.",
    ) { includeTags(HEAVY_TAG, HEAVY_CATEGORY) }

private fun Project.registerTierTest(
    plainTestTask: String,
    name: String,
    description: String,
    selectTags: JUnitPlatformOptions.() -> Unit,
) = tasks.register<Test>(name) {
    group = JavaBasePlugin.VERIFICATION_GROUP
    this.description = description
    val plainTests = tasks.named<Test>(plainTestTask)
    testClassesDirs = files(Callable<FileCollection> { plainTests.get().testClassesDirs })
    classpath = files(Callable<FileCollection> { plainTests.get().classpath })
    useJUnitPlatform { selectTags() }
    filter.isFailOnNoMatchingTests = false
}
