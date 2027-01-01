package dev.marzahn.conventions.toolchain.features

import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.name
import org.tomlj.Toml
import org.tomlj.TomlArray
import org.tomlj.TomlPosition

private val FLAG_CHANNELS = Channel.entries - Channel.DEBUG
private val FLAG_NAME = Regex("[A-Z][A-Z0-9_]*")

internal data class FeatureFlag(val name: String, val channels: Set<Channel>) {
    fun isOnIn(channel: Channel): Boolean = channel == Channel.DEBUG || channel in channels
}

internal fun readFlags(file: Path): List<FeatureFlag> {
    require(file.exists()) { "$file doesn't exist. Create it; without flags it can be empty." }
    fun failAt(position: TomlPosition, problem: String): Nothing = throw IllegalArgumentException(
        "${file.name}, line ${position.line()}: $problem. Allowed: a flag in capitals with the channels it is on " +
            """in, like NEW_PLAYER = ["canary", "nightly"]; the channels are ${idsOf(FLAG_CHANNELS)}.""",
    )

    fun channelsOf(flagName: String, ids: TomlArray): Set<Channel> =
        (0 until ids.size()).mapTo(mutableSetOf()) { index ->
            val position = checkNotNull(ids.inputPositionOf(index))
            val id = ids.get(index) as? String ?: failAt(position, "a channel of $flagName is not a string")
            FLAG_CHANNELS.find { it.id == id } ?: failAt(position, "unknown channel \"$id\"")
        }

    val toml = Toml.parse(file)
    toml.errors().firstOrNull()?.let { failAt(it.position(), it.message.orEmpty()) }
    return toml.keySet().map { name ->
        val position = checkNotNull(toml.inputPositionOf(listOf(name)))
        if (!FLAG_NAME.matches(name)) failAt(position, "\"$name\" is not a flag name")
        val channels = toml.get(listOf(name)) as? TomlArray ?: failAt(position, "$name has no list of channels")
        FeatureFlag(name, channelsOf(name, channels))
    }
}
