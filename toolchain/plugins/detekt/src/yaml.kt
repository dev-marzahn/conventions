package dev.marzahn.conventions.toolchain.detekt

import org.snakeyaml.engine.v2.api.Dump
import org.snakeyaml.engine.v2.api.DumpSettings
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

internal fun parseYaml(text: String): Map<String, Any?> =
    Load(LoadSettings.builder().build()).loadFromString(text).yamlEntries()

internal fun Any?.yamlEntries(): Map<String, Any?> =
    (this as? Map<*, *>).orEmpty().mapKeys { it.key.toString() }

internal fun Map<String, Any?>.toYaml(): String = Dump(DumpSettings.builder().build()).dumpToString(this)
