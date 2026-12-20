package dev.marzahn.conventions.rules

import com.google.common.truth.Truth
import kotlin.test.Asserter
import kotlin.test.Test
import kotlin.test.assertEquals
import org.assertj.core.api.Assertions
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class RestatedDesignValueTest {
    @get:Rule val project = TemporaryFolder()

    @Test
    fun `only direct design expectations in test sources are reported`() {
        designSource()
        layoutTest()
        fluentSources()
        source("testDebug", "Motion", """
            import kotlin.test.assertEquals
            import kotlin.time.Duration
            import kotlin.time.Duration.Companion.milliseconds
            import kotlin.time.Duration.Companion.seconds
            class Timing(val duration: Duration, val delay: Duration, val durationMillis: Int)
            val Timing.items get() = listOf(1, 2, 3)
            fun durations(animation: Timing, layout: Timing, transition: Timing, springSpec: Timing) {
                val timeouts = mapOf("layout" to 1.seconds)
                assertEquals(3, layout.items.size)
                assertEquals(1.seconds, timeouts.getValue("layout"))
                assertEquals(300, springSpec.durationMillis)
                kotlin.test.assertEquals(200.milliseconds, animation.duration)
                assertEquals(1.seconds, layout.delay)
                assertEquals(300, transition.durationMillis)
                assertEquals(Dimens.fadeMillis, animation.durationMillis)
            }
        """)
        assertEquals(
            listOf(
                "assertEquals(12.dp, width)",
                "assertEquals(300, springSpec.durationMillis)",
                "same(12.dp, width)",
                "org.junit.Assert.assertEquals(\"padding\", 12.dp, width)",
                "verifyThat(width).isEqualTo(8.dp)",
                "verifyThat(width).describedAs(\"width\").isEqualTo(8.dp)",
                "verifyThat(width).isNotNull().isEqualTo(8.dp)",
                "assertWithMessage(\"width\").that(width).isEqualTo(8.dp)",
                "assertEquals(-1.dp, width)",
                "assertEquals(Dimens.paddingPx, count)",
                "assertEquals(Palette.accent, tint.packed)",
                "assertEquals(actual = width, expected = Dimens.padding)",
                "assertThat(style.size).isEqualTo(16.sp)",
                "assertThat(style.spacing).isEqualTo(0.5.em)",
                "assertThat(offset).isEqualTo((-1).px)",
                "assertThat(tint).isEqualTo(Color(0xFF010203))",
                "Truth.assertThat(tint).isEqualTo(Color(1, 2, 3))",
                "kotlin.test.assertEquals(200.milliseconds, animation.duration)",
                "assertEquals(1.seconds, layout.delay)",
                "assertEquals(300, transition.durationMillis)",
                "assertEquals(Dimens.fadeMillis, animation.durationMillis)",
            ).sorted(),
            findings().sorted(),
        )
    }

    private fun designSource() {
        source("main", "Design", """
            import kotlin.test.assertEquals
            class Dp(val value: Int) : Comparable<Dp> {
                override fun compareTo(other: Dp) = value.compareTo(other.value)
                operator fun plus(other: Dp) = Dp(value + other.value)
                operator fun unaryMinus() = Dp(-value)
            }
            val Int.dp get() = Dp(this)
            val Int.px get() = this
            class TextUnit(val value: Double)
            val Int.sp get() = TextUnit(toDouble())
            val Double.em get() = TextUnit(this)
            class Color(val packed: Long)
            fun Color(r: Int, g: Int, b: Int) = Color((r * 65536 + g * 256 + b).toLong())
            object Palette { const val accent = 0xFF010203L }
            object Codes { const val mask = 0xFF010203L }
            object Dimens {
                const val paddingPx = 12
                const val columns = 3
                const val fadeMillis = 300
                val padding = 12.dp
                val computed get() = padding
                var mutable = 4.dp
            }
            class Bounds(val width: Dp)
            fun example() = assertEquals(12.dp, Dimens.padding)
        """)
    }

    private fun layoutTest() {
        source("test", "Layout", """
            import kotlin.test.assertEquals
            import kotlin.test.assertTrue
            import kotlin.time.Duration.Companion.seconds
            import com.google.common.truth.Truth.assertThat
            import com.google.common.truth.Truth.assertWithMessage
            import kotlin.test.assertEquals as same
            import org.assertj.core.api.Assertions.assertThat as verifyThat
            object recorder {
                fun assertEquals(a: Dp, b: Dp) = a == b
                fun assertThat(value: Dp) = this
                fun isEqualTo(value: Dp) = Unit
            }
            val fixture = 3.dp
            object network { val timeout = 2.seconds }
            fun checkLayout(width: Dp, bounds: Bounds, gap: Dp, red: Int, tint: Color, count: Int) {
                assertEquals(12.dp, width)
                same(12.dp, width)
                org.junit.Assert.assertEquals("padding", 12.dp, width)
                verifyThat(width).isEqualTo(8.dp)
                verifyThat(width).describedAs("width").isEqualTo(8.dp)
                verifyThat(width).isNotNull().isEqualTo(8.dp)
                assertWithMessage("width").that(width).isEqualTo(8.dp)
                recorder.assertEquals(12.dp, width)
                recorder.assertThat(width).isEqualTo(8.dp)
                assertEquals(-1.dp, width)
                assertEquals(-gap, width)
                assertEquals(-(1.dp + gap), width)
                assertEquals(Dimens.paddingPx, count)
                assertEquals(Dimens.columns, count)
                assertEquals(Palette.accent, tint.packed)
                assertEquals(Codes.mask, tint.packed)
                assertEquals(actual = width, expected = Dimens.padding)
                assertEquals(Dimens.padding + gap, width)
                assertEquals(12.dp + gap, width)
                assertEquals(Dimens.computed, width)
                assertEquals(Dimens.mutable, width)
                assertEquals(bounds.width, width)
                assertEquals(fixture, width)
                assertEquals(width, 12.dp)
                assertTrue(width >= 48.dp)
                assertTrue(width in 48.dp..96.dp)
                assertThat(width).isAtLeast(48.dp)
                assertEquals(1.seconds, network.timeout)
                assertEquals(Color(red, 0, 0), tint)
                assertEquals(300, count)
            }
        """)
    }

    private fun fluentSources() {
        source("commonTest", "Typography", """
            import org.assertj.core.api.Assertions.assertThat
            class Style(val size: TextUnit, val spacing: TextUnit)
            fun typography(style: Style, offset: Int) {
                assertThat(style.size).isEqualTo(16.sp)
                assertThat(style.spacing).isEqualTo(0.5.em)
                assertThat(offset).isEqualTo((-1).px)
            }
        """)
        source("androidDeviceTest", "Palette", """
            import com.google.common.truth.Truth
            import com.google.common.truth.Truth.assertThat
            fun palette(tint: Color) {
                assertThat(tint).isEqualTo(Color(0xFF010203))
                Truth.assertThat(tint).isEqualTo(Color(1, 2, 3))
            }
        """)
    }

    private fun findings(): List<String> {
        val config = project.newFile("detekt.yml").apply {
            writeText(
                """
                conventions:
                  active: true
                  RestatedDesignValue:
                    active: true
                """.trimIndent(),
            )
        }
        val issues = detektFindings(
            project.root, config, Asserter::class.java, Assertions::class.java, Truth::class.java, Rule::class.java,
        )
        return issues.map { it.entity.location }.groupBy { it.path }.flatMap { (path, locations) ->
            val lines = path.toFile().readLines()
            locations.map { lines[it.source.line - 1].trim() }
        }
    }

    private fun source(set: String, name: String, code: String) {
        val root = project.newFolder("src", "testApp", "src", set, "kotlin")
        val directory = when (set) {
            "main" -> root.resolve("x/src/test")
            "commonTest" -> root.resolve("com/acme/src")
            else -> root
        }
        directory.mkdirs()
        directory.resolve("$name.kt").writeText(code.trimIndent())
    }
}
