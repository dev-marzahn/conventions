package dev.marzahn.conventions.samples.tiers

class Archive(private val entries: List<String>) {
    fun find(name: String): String? = entries.find { it == name }
}
