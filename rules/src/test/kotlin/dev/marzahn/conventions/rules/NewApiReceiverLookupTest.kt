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
class NewApiReceiverLookupTest(private val source: String, private val expected: String?) {
    @Test
    fun `checks the receiver class before walking to supertypes`() {
        val rule = NewApi(TestConfig("minSdk" to 26, "apiDatabase" to database.path))
        val findings = rule.lintWithContext(
            environment,
            """
                import android.os.Device
                import android.os.Stoppable
                import java.util.zip.CRC32
                import java.util.zip.Checksum

                class SubCrc : CRC32()
                class SubDevice : Device()
                class SafeDevice : Device() {
                    override fun start() = Unit
                }
                $source
            """.trimIndent(),
        )
        assertEquals(listOfNotNull(expected), findings.map { it.message.substringBefore(" (minSdk") })
    }

    companion object {
        private val environment = createEnvironment()
        private val database = File(requireNotNull(javaClass.getResource("/api-versions.xml")).toURI())

        private const val CHECKSUM_UPDATE = "java/util/zip/Checksum.update([B)V requires API 34"
        private const val DEVICE_PAUSE = "android/os/Device.pause()V requires API 34"
        private const val STOPPABLE_PAUSE = "android/os/Stoppable.pause()V requires API 34"

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases() = listOf(
            arrayOf("fun f() = CRC32().update(byteArrayOf(1))", null),
            arrayOf("fun f() = CRC32().apply { update(byteArrayOf(1)) }", null),
            arrayOf("fun f(c: SubCrc) = c.update(byteArrayOf(1))", null),
            arrayOf("fun f(c: Any) { if (c is CRC32) c.update(byteArrayOf(1)) }", null),
            arrayOf("fun f(c: Checksum) { if (c is CRC32) c.update(byteArrayOf(1)) }", CHECKSUM_UPDATE),
            arrayOf("fun <T : CRC32> f(c: T) = c.update(byteArrayOf(1))", null),
            arrayOf("fun f(c: CRC32?) = c?.update(byteArrayOf(1))", null),
            arrayOf("val u: (ByteArray) -> Unit = CRC32()::update", null),
            arrayOf("val u: (CRC32, ByteArray) -> Unit = CRC32::update", null),
            arrayOf("class OverCrc : CRC32() { fun f(b: ByteArray) = super.update(b) }", null),
            arrayOf("fun f(c: Checksum) = c.update(byteArrayOf(1))", CHECKSUM_UPDATE),
            arrayOf("val u: (Checksum, ByteArray) -> Unit = Checksum::update", CHECKSUM_UPDATE),
            arrayOf("fun f(d: SubDevice) = d.pause()", DEVICE_PAUSE),
            arrayOf("fun f(s: Stoppable) = s.pause()", STOPPABLE_PAUSE),
            arrayOf("fun f(d: SafeDevice) = d.start()", null),
        )
    }
}
