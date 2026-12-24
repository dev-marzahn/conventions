package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.gradle.api.GradleException

class AppVersionTest {
    @Test
    fun `a release or prerelease keeps its text as the name, without a leading v`() {
        assertEquals("102.11.0", AppVersion.parse("102.11.0").name)
        assertEquals("102.11.0", AppVersion.parse("v102.11.0").name)
        assertEquals("102.11.0+5.abc1234", AppVersion.parse("102.11.0+5.abc1234").name)
        assertEquals("102.11.0+5.abc1234", AppVersion.parse("v102.11.0+5.abc1234").name)
    }

    @Test
    fun `each later build installs over the earlier one, whatever its ABI`() {
        val history = listOf(
            "0.0.0",
            "0.0.0+1.abc1234",
            "0.0.0+20000.abc1234",
            "0.0.1",
            "0.1.0",
            "100.0.0",
            "100.0.0+1.abc1234",
            "100.0.0+2.abc1234",
            "100.0.0+20000.abc1234",
            "100.0.1",
            "100.0.99+7.abc1234",
            "100.1.0",
            "100.99.99+7.abc1234",
            "101.0.0",
            "200.0.0",
            "2098.99.99",
        )
        history.zipWithNext { earlier, later ->
            SplitAbi.entries.forEach { abi -> assertInstallsOver(codeOf(earlier, abi), codeOf(later, abi), later) }
            assertInstallsOver(AppVersion.parse(earlier).code, AppVersion.parse(later).code, later)
        }
    }

    @Test
    fun `the next release has a higher code than every build before it, even when the app stops splitting`() {
        mapOf(
            "0.0.0" to "0.0.1",
            "100.0.0+20000.abc1234" to "100.0.1",
            "100.99.99" to "101.0.0",
        ).forEach { (last, next) ->
            assertTrue(SplitAbi.entries.maxOf { codeOf(last, it) } < AppVersion.parse(next).code, "$next after $last")
        }
    }

    @Test
    fun `the first shared build installs over what each app published at the same version`() {
        assertInstallsOver(10_002_001, codeOf("100.2.0", SplitAbi.ArmeabiV7a), "Gloriana armeabi-v7a")
        assertInstallsOver(10_002_002, codeOf("100.2.0", SplitAbi.Arm64V8a), "Gloriana arm64-v8a")
        assertInstallsOver(10_002_003, codeOf("100.2.0", SplitAbi.X8664), "Gloriana x86_64")
        assertInstallsOver(1_000_400, AppVersion.parse("100.4.0").code, "Tessera")
        assertInstallsOver(100_000_299, AppVersion.parse("100.0.2").code, "Omnarr")
        assertInstallsOver(100_000_301, AppVersion.parse("100.0.2+1.abc1234").code, "Omnarr canary")
        assertInstallsOver(22, AppVersion.parse("0.0.0+21.abc1234").code, "Tabs canary")
        assertInstallsOver(10_000, AppVersion.parse("0.0.0+9999.abc1234").code, "Tabs' highest canary")
    }

    @Test
    fun `a 64-bit ABI has a higher code than the 32-bit one of its family, and no two ABIs share one`() {
        assertTrue(codeOf("100.2.0", SplitAbi.ArmeabiV7a) < codeOf("100.2.0", SplitAbi.Arm64V8a))
        assertTrue(codeOf("100.2.0", SplitAbi.X86) < codeOf("100.2.0", SplitAbi.X8664))
        val codes = SplitAbi.entries.map { codeOf("100.2.0", it) } + AppVersion.parse("100.2.0").code
        assertEquals(codes.distinct(), codes)
    }

    @Test
    fun `a version in another format is refused, naming the property and the value`() {
        listOf(
            "",
            "dev",
            "102.11",
            "102.11.0-p1",
            "102.11.0+5",
            "102.11.0+abc1234",
            "vv102.11.0",
            "102.11.0 ",
        ).forEach {
            assertContains(refusalOf(it), "conventionsVersion is '$it', but must be X.Y.Z or X.Y.Z+N.<sha>")
        }
    }

    @Test
    fun `a version too high for a versionCode is refused, naming the property, the value and the limit`() {
        mapOf(
            "2099.0.0" to "first number can be at most 2098",
            "99999999999.0.0" to "first number can be at most 2098",
            "100.100.0" to "second number can be at most 99",
            "100.0.100+5.abc1234" to "third number can be at most 99",
        ).forEach { (version, limit) ->
            val refusal = refusalOf(version)
            assertContains(refusal, "conventionsVersion is '$version'")
            assertContains(refusal, limit)
            assertContains(refusal, "2100000000")
        }
        assertTrue(codeOf("2098.99.99", SplitAbi.X8664) <= 2_100_000_000)
    }

    private fun codeOf(version: String, abi: SplitAbi): Int = AppVersion.parse(version).codeFor(abi)

    private fun assertInstallsOver(installed: Int, update: Int, name: String) =
        assertTrue(update >= installed, "$name: $update can't be installed over $installed")

    private fun refusalOf(version: String): String =
        assertFailsWith<GradleException>(version) { AppVersion.parse(version) }.message.orEmpty()
}
