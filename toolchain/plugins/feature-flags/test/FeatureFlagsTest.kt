package dev.marzahn.conventions.toolchain.features

import java.nio.file.Path
import kotlin.io.path.div
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.io.TempDir

class FeatureFlagsTest {
    @TempDir
    lateinit var directory: Path

    @Test
    fun `a flag is on in the channels it lists, and every flag is on in debug`() {
        val flags = flagsIn(
            """
            ON_IN_CANARY = ["canary"]
            ON_IN_NIGHTLY = ["nightly"]
            RELEASED = ["canary", "nightly", "release"]
            OFF = []
            """.trimIndent(),
        )

        mapOf(
            "canary" to setOf("ON_IN_CANARY", "RELEASED"),
            "nightly" to setOf("ON_IN_NIGHTLY", "RELEASED"),
            "release" to setOf("RELEASED"),
            "debug" to setOf("ON_IN_CANARY", "ON_IN_NIGHTLY", "RELEASED", "OFF"),
        ).forEach { (channel, expected) ->
            val isOnInChannel = flags.filter { it.isOnIn(Channel.parse(channel)) }.map { it.name }
            assertEquals(expected, isOnInChannel.toSet(), channel)
        }
    }

    @Test
    fun `an empty file has no flags`() {
        assertEquals(emptyList(), flagsIn(""))
    }

    @Test
    fun `an unknown channel is refused, naming the variable, the value and what is allowed`() {
        listOf("beta", "", "Canary").forEach { channel ->
            val refusal = assertFailsWith<IllegalArgumentException> { Channel.parse(channel) }.message.orEmpty()
            assertContains(refusal, "Unknown channel \"$channel\" in the environment variable CONVENTIONS_CHANNEL")
            assertContains(refusal, "allowed: canary, nightly, release, debug")
        }
    }

    @Test
    fun `a missing file is refused, naming it`() {
        val missing = directory / "features.toml"
        val refusal = assertFailsWith<IllegalArgumentException> { readFlags(missing) }.message.orEmpty()
        assertContains(refusal, "$missing doesn't exist")
    }

    @Test
    fun `a malformed line is refused, naming the line and what is allowed`() {
        mapOf(
            """NEW_PLAYER = ["canary", "beta"]""" to "unknown channel \"beta\"",
            """NEW_PLAYER = ["debug"]""" to "unknown channel \"debug\"",
            """NEW_PLAYER = [["canary"]]""" to "a channel of NEW_PLAYER is not a string",
            """NEW_PLAYER = "canary"""" to "NEW_PLAYER has no list of channels",
            """new-player = ["canary"]""" to "\"new-player\" is not a flag name",
            """OLD_PLAYER = ["canary"]""" to "OLD_PLAYER",
            """NEW_PLAYER = canary""" to "",
        ).forEach { (line, problem) ->
            val refusal = assertFailsWith<IllegalArgumentException>(line) { flagsIn("OLD_PLAYER = []\n$line") }
                .message.orEmpty()
            assertContains(refusal, Regex("features.toml, line 2: .*${Regex.escape(problem)}"))
            assertContains(refusal, "the channels are canary, nightly, release.")
        }
    }

    private fun flagsIn(toml: String): List<FeatureFlag> =
        readFlags((directory / "features.toml").apply { writeText(toml) })
}
