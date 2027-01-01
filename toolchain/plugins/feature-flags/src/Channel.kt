package dev.marzahn.conventions.toolchain.features

private const val CHANNEL_VARIABLE = "CONVENTIONS_CHANNEL"

internal enum class Channel {
    CANARY,
    NIGHTLY,
    RELEASE,
    DEBUG,
    ;

    val id: String = name.lowercase()

    companion object {
        fun ofBuild(): Channel = System.getenv(CHANNEL_VARIABLE)?.let(::parse) ?: RELEASE

        fun parse(id: String): Channel = requireNotNull(entries.find { it.id == id }) {
            """Unknown channel "$id" in the environment variable $CHANNEL_VARIABLE; allowed: ${idsOf(entries)}."""
        }
    }
}

internal fun idsOf(channels: List<Channel>): String = channels.joinToString { it.id }
