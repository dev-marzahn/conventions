package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

@Category(SampleBuilds::class)
class DetektComposeConfigTest {
    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun `Compose patterns and previews pass under the shared detekt config`() {
        val sample = SampleBuild(dir.root, "conventions.detekt", """apply(plugin = "org.jetbrains.kotlin.jvm")""")
        sample.write("src/main/kotlin/sample/ComposeStubs.kt", COMPOSE_STUBS)
        sample.write("src/main/kotlin/sample/ComposeScreen.kt", composeScreenSource())

        val result = sample.run("check")

        assertEquals(TaskOutcome.SUCCESS, result.task(":detektMain")?.outcome)
    }

    @Test
    fun `plain Kotlin and non-preview composables still report each waived rule`() {
        val sample = SampleBuild(dir.root, "conventions.detekt", """apply(plugin = "org.jetbrains.kotlin.jvm")""")
        sample.write("src/main/kotlin/sample/ComposeStubs.kt", COMPOSE_STUBS)
        sample.write("src/main/kotlin/sample/PlainViolations.kt", PLAIN_VIOLATIONS)
        sample.write("src/main/kotlin/sample/PlainMany.kt", plainManySource())
        sample.write("src/main/kotlin/sample/ComposableMany.kt", composableManySource())

        val result = sample.runAndFail("check")

        assertEquals(TaskOutcome.FAILED, result.task(":detektMain")?.outcome)
        assertContains(result.output, Regex("""PlainViolations\.kt:3:.*\[TopLevelPropertyNaming]"""))
        assertContains(result.output, Regex("""PlainViolations\.kt:4:.*\[TopLevelPropertyNaming]"""))
        assertContains(result.output, Regex("""PlainViolations\.kt:6:.*\[LongParameterList]"""))
        assertContains(result.output, Regex("""PlainViolations\.kt:16:.*\[MagicNumber]"""))
        assertContains(result.output, Regex("""PlainViolations\.kt:19:.*\[UnusedPrivateFunction]"""))
        assertContains(result.output, Regex("""PlainViolations\.kt:22:.*\[UnusedPrivateFunction]"""))
        assertContains(result.output, Regex("""PlainMany\.kt:.*\[TooManyFunctions]"""))
        assertContains(result.output, Regex("""ComposableMany\.kt:.*\[TooManyFunctions]"""))
    }

    private fun composeScreenSource(): String =
        buildString {
            appendLine(COMPOSE_SCREEN_HEADER.trimIndent())
            for (index in 1..10) {
                appendLine()
                appendLine("@Composable")
                appendLine("""fun Section$index() = DetailCard("section-$index")""")
            }
            for (annotation in previewAnnotations) {
                appendLine()
                appendLine("@$annotation")
                appendLine("@Composable")
                appendLine("""private fun ${annotation}Sample() = DetailCard("$annotation")""")
            }
        }

    private fun plainManySource(): String =
        buildString {
            appendLine("package sample")
            appendLine()
            for (index in 1..12) {
                appendLine("fun plainFunction$index(): Int = $index")
            }
        }

    private fun composableManySource(): String =
        buildString {
            appendLine("package sample")
            appendLine()
            for (index in 1..12) {
                appendLine("@Composable")
                appendLine("fun ComposableSection$index(): Int = $index")
            }
        }

    private companion object {
        val previewAnnotations = listOf(
            "Preview",
            "PreviewLightDark",
            "PreviewScreenSizes",
            "PreviewFontScale",
            "PreviewDynamicColors",
        )

        const val PLAIN_VIOLATIONS = """
            package sample

            const val lowerCamel = 1
            const val Mixed_Case = 2

            fun plainLong(
                first: Int = 1,
                second: Int = 2,
                third: Int = 3,
                fourth: Int = 4,
                fifth: Int = 5,
                sixth: Int = 6,
            ): Int = first + second + third + fourth + fifth + sixth

            fun plainLayout() {
                render(16.dp, 14.sp, 0.5f)
            }

            private fun unusedHelper(): Int = lowerCamel + Mixed_Case

            @Composable
            private fun UnusedPrivateComposable() {
                render(16.dp, 14.sp, 0.5f)
            }
            """

        const val COMPOSE_SCREEN_HEADER = """
            package sample

            const val BrandAccentHex = 0xFFEA6D7E
            const val LEGACY_CONSTANT = "ok"
            val DefaultPadding = 16.dp

            @Composable
            fun DetailCard(
                title: String,
                subtitle: String = "",
                badge: String = "",
                expanded: Boolean = false,
                enabled: Boolean = true,
                onClick: () -> Unit = {},
                onDismiss: () -> Unit = {},
            ) {
                render(16.dp, 14.sp, 0.5f)
                if (expanded && enabled) {
                    onClick()
                    onDismiss()
                }
                check(title.length + subtitle.length + badge.length >= 0)
            }
            """

        const val COMPOSE_STUBS = """
            package sample

            annotation class Composable
            annotation class Preview
            annotation class PreviewLightDark
            annotation class PreviewScreenSizes
            annotation class PreviewFontScale
            annotation class PreviewDynamicColors

            @JvmInline
            value class Dp(val value: Int)

            @JvmInline
            value class TextUnit(val value: Int)

            val Int.dp: Dp get() = Dp(this)
            val Int.sp: TextUnit get() = TextUnit(this)

            fun render(padding: Dp, fontSize: TextUnit, alpha: Float) {
                require(padding.value >= 0 && fontSize.value >= 0 && alpha >= 0f)
            }
            """
    }
}
