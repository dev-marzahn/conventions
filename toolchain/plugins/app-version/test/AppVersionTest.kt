package dev.marzahn.conventions.toolchain.version

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AppVersionTest {
    @Test
    fun `a release or prerelease keeps its text as the name, without a leading v`() {
        assertEquals("102.11.0", AppVersion.parse("102.11.0").name)
        assertEquals("102.11.0", AppVersion.parse("v102.11.0").name)
        assertEquals("102.11.0+5.abc1234", AppVersion.parse("102.11.0+5.abc1234").name)
        assertEquals("102.11.0+5.abc1234", AppVersion.parse("v102.11.0+5.abc1234").name)
    }

    @Test
    fun `a build has the versionCode that the Gradle plugin gives an APK without splits`() {
        mapOf(
            "0.0.0" to 10_000,
            "102.11.0" to 102_120_000,
            "102.11.0+5.abc1234" to 102_120_000,
            "100.2.3" to 100_030_300,
        ).forEach { (version, code) -> assertEquals(code, AppVersion.parse(version).code, version) }
    }

    @Test
    fun `a DMG has the three numbers alone, and none below the lowest version macOS accepts`() {
        mapOf(
            "102.11.0" to "102.11.0",
            "v102.11.0+5.abc1234" to "102.11.0",
            "1.0.0" to "1.0.0",
            "0.0.0" to null,
            "0.9.1" to null,
        ).forEach { (version, desktop) -> assertEquals(desktop, AppVersion.parse(version).desktop, version) }
    }

    @Test
    fun `each later build installs over the earlier one`() {
        val codes = listOf(
            "0.0.0",
            "0.0.0+20000.abc1234",
            "0.0.1",
            "0.1.0",
            "100.0.0",
            "100.0.0+1.abc1234",
            "100.0.0+20000.abc1234",
            "100.0.1",
            "100.0.99+7.abc1234",
            "100.1.0",
            "100.99.99+7.abc1234",
            "101.0.0",
            "2098.99.99",
        ).map { AppVersion.parse(it).code }
        assertEquals(codes.sorted(), codes)
    }

    @Test
    fun `a version in another format is refused, naming the variable, the value and the allowed form`() {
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
            assertContains(refusalOf(it), "CONVENTIONS_VERSION is '$it', but must be X.Y.Z or X.Y.Z+N.<sha>")
        }
    }

    @Test
    fun `a version too high for a versionCode is refused, naming the variable, the value and the limit`() {
        mapOf(
            "2099.0.0" to "first number can be at most 2098",
            "99999999999.0.0" to "first number can be at most 2098",
            "100.100.0" to "second number can be at most 99",
            "100.0.100+5.abc1234" to "third number can be at most 99",
        ).forEach { (version, limit) ->
            val refusal = refusalOf(version)
            assertContains(refusal, "CONVENTIONS_VERSION is '$version'")
            assertContains(refusal, "$limit in X.Y.Z or X.Y.Z+N.<sha>")
            assertContains(refusal, "2100000000")
        }
    }

    private fun refusalOf(version: String): String =
        assertFailsWith<IllegalArgumentException>(version) { AppVersion.parse(version) }.message.orEmpty()
}
