package dev.marzahn.conventions.gradle

import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.register
import org.gradle.work.DisableCachingByDefault
import org.tomlj.Toml
import org.tomlj.TomlArray
import org.tomlj.TomlPosition

private const val CHANNEL_PROPERTY = "conventionsChannel"
private const val FEATURES_FILE = "features.toml"
private const val FEATURES_PACKAGE = "dev.marzahn.conventions.features"

private val FLAG_NAME = Regex("[A-Z][A-Z0-9_]*")

internal enum class Channel {
    CANARY,
    NIGHTLY,
    RELEASE,
    DEBUG,
    ;

    val id: String = name.lowercase()
}

private val FLAG_CHANNELS = Channel.entries - Channel.DEBUG

private data class FeatureFlag(val name: String, val channels: Set<Channel>) {
    fun isOnIn(channel: Channel): Boolean = channel == Channel.DEBUG || channel in channels
}

@DisableCachingByDefault(because = "Writing a short source file is cheaper than fetching it from a cache.")
internal abstract class GenerateFeatures : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val flagsFile: RegularFileProperty

    @get:Input
    abstract val channel: Property<Channel>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val flags = readFlags(flagsFile.get().asFile)
        val source = outputDirectory.file("${FEATURES_PACKAGE.replace('.', '/')}/Features.kt").get().asFile
        source.parentFile.mkdirs()
        source.writeText(featuresSource(flags, channel.get()))
    }
}

internal fun Project.conventionsChannel(): Provider<Channel> =
    providers.gradleProperty(CHANNEL_PROPERTY).map(::channelOf).orElse(Channel.RELEASE)

internal fun Project.registerFeatures(
    taskName: String,
    buildChannel: Provider<Channel>,
): TaskProvider<GenerateFeatures> =
    tasks.register<GenerateFeatures>(taskName) {
        description = "Generates the Features object from $FEATURES_FILE for the channel being built."
        flagsFile.set(layout.projectDirectory.file(FEATURES_FILE))
        channel.set(buildChannel)
        outputDirectory.set(layout.buildDirectory.dir("generated/features/$taskName"))
    }

private fun channelOf(id: String): Channel =
    Channel.entries.find { it.id == id }
        ?: throw GradleException(
            """Unknown channel "$id" in the Gradle property $CHANNEL_PROPERTY; allowed: ${idsOf(Channel.entries)}.""",
        )

private fun idsOf(channels: List<Channel>): String = channels.joinToString { it.id }

private fun readFlags(file: File): List<FeatureFlag> {
    val toml = Toml.parse(file.toPath())
    toml.errors().firstOrNull()?.let { failAt(it.position(), "${it.message}") }
    return toml.keySet().map { name ->
        val position = checkNotNull(toml.inputPositionOf(listOf(name)))
        if (!FLAG_NAME.matches(name)) failAt(position, "\"$name\" is not a flag name")
        val channels = toml.get(listOf(name)) as? TomlArray ?: failAt(position, "$name has no list of channels")
        FeatureFlag(name, flagChannels(name, channels))
    }
}

private fun flagChannels(flagName: String, ids: TomlArray): Set<Channel> =
    (0 until ids.size()).mapTo(mutableSetOf()) { index ->
        val position = checkNotNull(ids.inputPositionOf(index))
        val id = ids.get(index) as? String ?: failAt(position, "a channel of $flagName is not a string")
        FLAG_CHANNELS.find { it.id == id } ?: failAt(position, "unknown channel \"$id\"")
    }

private fun failAt(position: TomlPosition, problem: String): Nothing =
    throw GradleException(
        "$FEATURES_FILE, line ${position.line()}: $problem. Allowed: a flag in capitals with the channels it is on " +
            """in, like NEW_PLAYER = ["canary", "nightly"]; the channels are ${idsOf(FLAG_CHANNELS)}.""",
    )

private fun featuresSource(flags: List<FeatureFlag>, channel: Channel): String = buildString {
    appendLine("package $FEATURES_PACKAGE")
    appendLine()
    appendLine("public object Features {")
    flags.forEach { appendLine("    public const val ${it.name}: Boolean = ${it.isOnIn(channel)}") }
    appendLine("}")
}
