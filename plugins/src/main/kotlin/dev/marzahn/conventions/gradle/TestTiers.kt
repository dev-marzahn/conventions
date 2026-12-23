package dev.marzahn.conventions.gradle

import com.android.build.api.variant.HasHostTests
import com.android.build.api.variant.HostTestBuilder
import dev.marzahn.conventions.gradle.selection.recordDurationsOf
import dev.marzahn.conventions.gradle.selection.runOnlyAffectedTests
import java.util.concurrent.Callable
import org.gradle.api.DomainObjectSet
import org.gradle.api.Project
import org.gradle.api.file.FileCollection
import org.gradle.api.plugins.JavaBasePlugin
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.junitplatform.JUnitPlatformOptions
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.the
import org.gradle.kotlin.dsl.withType

internal const val FAST_CHECK_TASK = "fastCheck"

private const val HEAVY_TAG = "heavy"
private const val HEAVY_CATEGORY = "dev.marzahn.conventions.testing.Heavy"
private const val HEAVY_TEST_TASK = "heavyTest"
private const val HEAVY_SELECTION = "tagged \"$HEAVY_TAG\" or in the JUnit 4 category $HEAVY_CATEGORY"

interface TestTiersExtension {
    val ownTags: DomainObjectSet<String>
    val fastTestLimitSeconds: Property<Int>
}

internal class UnitTests(
    val testTask: String,
    val implementationConfiguration: String,
    val runtimeOnlyConfiguration: String,
    val compileTasks: Provider<Set<String>>,
)

private enum class Tier(val selectTags: JUnitPlatformOptions.() -> Unit) {
    FAST({ excludeTags(HEAVY_TAG, HEAVY_CATEGORY) }),
    HEAVY({ includeTags(HEAVY_TAG, HEAVY_CATEGORY) }),
}

internal fun Project.registerTestTiers(unitTests: UnitTests) {
    addJUnitPlatform(unitTests)
    tasks.withType<Test>().named { it == unitTests.testTask }.configureEach { runOnly(Tier.FAST) }
    val fastTest = registerFastTest(
        unitTests.testTask,
        name = "fastTest",
        description = "Runs the unit tests not $HEAVY_SELECTION.",
    )
    registerHeavyTest(unitTests.testTask, name = HEAVY_TEST_TASK)
    tasks.register(FAST_CHECK_TASK) {
        group = JavaBasePlugin.VERIFICATION_GROUP
        description = "Runs the fast checks: compiles every target and runs the unit tests not $HEAVY_SELECTION."
        dependsOn(fastTest)
        dependsOn(unitTests.compileTasks.map { names -> names.map { tasks.named(it) } })
    }
    rootProject.pluginManager.withPlugin(AFFECTED_CHECK_PLUGIN) {
        val affectedTest = registerFastTest(
            unitTests.testTask,
            name = "affectedTest",
            description = "Runs the unit tests of fastTest that a change since the base branch can reach.",
        )
        runOnlyAffectedTests(affectedTest)
        recordDurationsOf(fastTest)
    }
}

internal fun Project.addHostTestsToHeavyTier(variant: HasHostTests) {
    variant.hostTests[HostTestBuilder.UNIT_TEST_TYPE]?.withTestTaskProvider { hostTests ->
        hostTests.configure { runOnly(Tier.FAST) }
        val heavyHostTests = registerHeavyTest(hostTests.name, name = "${hostTests.name}Heavy")
        tasks.named(HEAVY_TEST_TASK) { finalizedBy(heavyHostTests) }
    }
}

private fun Test.runOnly(tier: Tier) {
    val ownTags = project.the<TestTiersExtension>().ownTags
    useJUnitPlatform {
        tier.selectTags(this)
        ownTags.all { excludeTags(this) }
    }
}

private fun Project.addJUnitPlatform(unitTests: UnitTests) {
    dependencies.add(unitTests.implementationConfiguration, dependencies.platform("org.junit:junit-bom:$JUNIT_VERSION"))
    dependencies.add(unitTests.implementationConfiguration, "org.jetbrains.kotlin:kotlin-test-junit5")
    dependencies.add(unitTests.implementationConfiguration, "$CONVENTIONS_GROUP:testing:$CONVENTIONS_VERSION")
    dependencies.add(unitTests.runtimeOnlyConfiguration, "org.junit.platform:junit-platform-launcher")
    dependencies.add(unitTests.runtimeOnlyConfiguration, "org.junit.vintage:junit-vintage-engine")
}

private fun Project.registerFastTest(plainTestTask: String, name: String, description: String): TaskProvider<Test> {
    val limitSeconds = the<TestTiersExtension>().fastTestLimitSeconds
    return registerTierTest(plainTestTask, name, description, Tier.FAST)
        .apply { configure { failTestsOver(limitSeconds) } }
}

private fun Project.registerHeavyTest(plainTestTask: String, name: String) =
    registerTierTest(
        plainTestTask,
        name = name,
        description = "Runs the tests $plainTestTask leaves out: those $HEAVY_SELECTION.",
        tier = Tier.HEAVY,
    )

private fun Project.registerTierTest(
    plainTestTask: String,
    name: String,
    description: String,
    tier: Tier,
) = tasks.register<Test>(name) {
    group = JavaBasePlugin.VERIFICATION_GROUP
    this.description = description
    val plainTests = tasks.named<Test>(plainTestTask)
    testClassesDirs = files(Callable<FileCollection> { plainTests.get().testClassesDirs })
    classpath = files(Callable<FileCollection> { plainTests.get().classpath })
    runOnly(tier)
    filter.isFailOnNoMatchingTests = false
}
