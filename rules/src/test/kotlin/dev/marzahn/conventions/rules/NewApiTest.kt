package dev.marzahn.conventions.rules

import dev.detekt.test.TestConfig
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.createEnvironment
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class NewApiTest(private val source: String, private val expected: String?) {
    @Test
    fun `reports only unsafe platform references`() {
        val database = File(requireNotNull(javaClass.getResource("/api-versions.xml")).toURI())
        val rule = NewApi(TestConfig("minSdk" to 26, "apiDatabase" to database.path))
        val findings = rule.lintWithContext(
            environment,
            """
                import android.os.Build.VERSION.SDK_INT
                import android.os.Build.VERSION_CODES.TIRAMISU
                import android.os.Device
                import androidx.annotation.*
                import android.annotation.TargetApi

                class Phone : Device()
                val modern get() = SDK_INT >= TIRAMISU
                @ChecksSdkIntAtLeast(api = 33) fun supported() = modern
                @ChecksSdkIntAtLeast(parameter = 0) fun atLeast(n: Int, flag: Boolean = true) = SDK_INT >= n && flag
                val inverted = SDK_INT >= 33
                    get() = !field
                val block: Boolean get() { return SDK_INT >= 33 }
                $source
            """.trimIndent(),
            """
                package androidx.annotation
                annotation class RequiresApi(val value: Int = 1, val api: Int = 1)
                annotation class ChecksSdkIntAtLeast(val api: Int = -1, val parameter: Int = -1)
            """.trimIndent(),
            "package android.annotation\nannotation class TargetApi(val value: Int)",
        )
        assertEquals(listOfNotNull(expected), findings.map { it.message.substringBefore(" (minSdk") })
    }

    companion object {
        private val environment = createEnvironment()
        private const val START = "android/os/Device.start()V requires API 33"
        private const val SET_LEVEL = "android/os/Device.setLevel(I)V requires API 32"
        private const val NAMED_DEVICE = "android/os/Device.<init>(Ljava/lang/String;)V requires API 31"

        private val operators = listOf(
            arrayOf("fun f(d: Device) { d.level++ }", SET_LEVEL),
            arrayOf("fun f(d: Device) { --d.level }", SET_LEVEL),
            arrayOf("fun f(d: Device) { d.level += 1 }", SET_LEVEL),
            arrayOf("fun f(d: Device) = d[0]", "android/os/Device.get(I)I requires API 31"),
            arrayOf("fun f(d: Device) { d[0] = 2 }", "android/os/Device.set(II)V requires API 32"),
            arrayOf("@RequiresApi(31) fun f(d: Device) { d[0]++ }", "android/os/Device.set(II)V requires API 32"),
            arrayOf("fun f(d: Device) = d + 2", "android/os/Device.plus(I)I requires API 33"),
            arrayOf("fun f(d: Device) = -d", "android/os/Device.unaryMinus()I requires API 34"),
            arrayOf("@RequiresApi(34) fun f(d: Device) { d[0] += -d; d.level++ }", null),
        )

        private val mappedTypesAndConstructors = listOf(
            arrayOf(
                "fun f(m: Map<String, Int>) = m.getOrDefault(\"a\", 0)",
                "java/util/Map.getOrDefault(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object; requires API 27",
            ),
            arrayOf(
                "fun f(l: MutableList<String>) = l.removeFirst()",
                "java/util/List.removeFirst()Ljava/lang/Object; requires API 35",
            ),
            arrayOf("fun f(m: Map<String, Int>) = m.get(\"a\")", null),
            arrayOf("@RequiresApi(35) fun f(l: MutableList<String>) = l.removeFirst()", null),
            arrayOf("class P : Device(\"x\")", NAMED_DEVICE),
            arrayOf("val o = object : Device(\"x\") {}", NAMED_DEVICE),
            arrayOf("class P : Device { constructor() : super(\"x\") }", NAMED_DEVICE),
            arrayOf("@RequiresApi(31) class P : Device(\"x\")", null),
        )

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases() = operators + mappedTypesAndConstructors + listOf(
            arrayOf("fun f(d: Device) = d.start()", START),
            arrayOf("fun f(d: Device) = d.pause()", "android/os/Stoppable.pause()V requires API 34"),
            arrayOf("fun f() { val d = Device(); d.start() }", START),
            arrayOf("fun f(d: Phone) = d.start()", START),
            arrayOf("fun f(d: Device) = d.stop()", "android/os/Device.stop()V requires API 30"),
            arrayOf(
                "fun f(d: Device) = d.start(\"x\")",
                "android/os/Device.start(Ljava/lang/String;)V requires API 34",
            ),
            arrayOf("val d = Device(\"x\")", NAMED_DEVICE),
            arrayOf("val state = Device().state", "android/os/Device.state requires API 29"),
            arrayOf("val mode = Device.MODE", "android/os/Device.MODE requires API 36.1"),
            arrayOf("fun f(d: Device) { d.level = d.level }", SET_LEVEL),
            arrayOf("fun f(d: Device) { if (SDK_INT >= TIRAMISU) d.start() }", null),
            arrayOf("fun f(d: Device) { val ok = SDK_INT > 32; if (ok) d.start() }", null),
            arrayOf("fun f(d: Device) { if (modern) d.start() }", null),
            arrayOf("fun f() = if (SDK_INT >= 37) Device.MODE else null", null),
            arrayOf("fun f(d: Device) = SDK_INT >= 29 && d.state > 0", null),
            arrayOf("fun f(d: Device) { if (SDK_INT >= 33) Unit else d.start() }", START),
            arrayOf("@RequiresApi(32) fun f(d: Device) = d.start()", START),
            arrayOf("fun f(d: Device, SDK_INT: Int) { if (SDK_INT >= 33) d.start() }", START),
            arrayOf("fun f(d: Device) { if (supported()) d.start() }", null),
            arrayOf("@RequiresApi(api = 33) fun f(d: Device) = d.start()", null),
            arrayOf("@TargetApi(TIRAMISU) class Screen { fun f(d: Device) = d.start() }", null),
            arrayOf("fun f(d: Device) { if (SDK_INT < 33) return; d.start() }", null),
            arrayOf("fun f(d: Device) { if (32 >= SDK_INT) Unit else d.start() }", null),
            arrayOf("fun f(d: Device) { if (SDK_INT >= 32) d.start() }", START),
            arrayOf("fun f(d: Device, flag: Boolean) { if (SDK_INT >= 33 || flag) d.start() }", START),
            arrayOf("fun f(d: Device) { if (!supported()) d.start() }", START),
            arrayOf("fun f(d: Device) { if (inverted) d.start() }", START),
            arrayOf("fun f(d: Device) { if (!inverted) Unit else d.start() }", START),
            arrayOf("fun f(d: Device) { if (block) d.start() }", null),
            arrayOf("fun f(d: Device) { when { SDK_INT >= 33 -> d.start(); else -> Unit } }", null),
            arrayOf("fun f(d: Device) { when { SDK_INT < 33 -> Unit; else -> d.start() } }", null),
            arrayOf("fun f(d: Device, x: Boolean) { when { x -> Unit; SDK_INT >= 33 -> d.start() } }", null),
            arrayOf("fun f(d: Device) { when { SDK_INT >= 33 -> Unit; else -> d.start() } }", START),
            arrayOf("fun f(d: Device) { when { SDK_INT >= 32 -> d.start(); else -> Unit } }", START),
            arrayOf("fun f(d: Device, x: Boolean) { when { x, SDK_INT >= 33 -> d.start() } }", START),
            arrayOf("fun f(d: Device) { if ((SDK_INT) >= 33) d.start() }", null),
            arrayOf("fun f(d: Device) { if (SDK_INT != 33) return; d.start() }", null),
            arrayOf("fun f(d: Device) { if (SDK_INT == 33) d.start() }", null),
            arrayOf("fun f(d: Device) { if (SDK_INT != 33) d.start() }", START),
            arrayOf("fun f(d: Device) { if (SDK_INT < 33) throw Error(); d.start() }", null),
            arrayOf("fun f(d: Device) { if (atLeast(33)) d.start() }", null),
            arrayOf("fun f(d: Device) { if (atLeast(flag = true, n = 33)) d.start() }", null),
            arrayOf("fun f(d: Device) { if (atLeast(32)) d.start() }", START),
            arrayOf("fun f(d: Device, n: Int) { if (atLeast(n)) d.start() }", START),
            arrayOf("fun f() = Device().start(1)", null),
            arrayOf("fun f(r: java.security.SecureRandom) = r.nextBytes(ByteArray(8))", null),
            arrayOf("val fill: (ByteArray) -> Unit = java.security.SecureRandom()::nextBytes", null),
        )
    }
}
