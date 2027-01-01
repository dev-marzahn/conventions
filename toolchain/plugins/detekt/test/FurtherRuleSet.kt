package dev.marzahn.conventions.toolchain.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider
import java.net.URI
import java.nio.file.FileSystems
import java.nio.file.Path
import kotlin.io.path.createParentDirectories
import kotlin.io.path.writeText
import org.jetbrains.kotlin.psi.KtNamedFunction

class FurtherRuleSet : RuleSetProvider {
    override val ruleSetId = RuleSetId("further")
    override fun instance() = RuleSet(ruleSetId, listOf(::NoFunctions))
}

class NoFunctions(config: Config) : Rule(config, "Reports every function.") {
    override fun visitNamedFunction(function: KtNamedFunction) {
        report(Finding(Entity.from(function), description))
    }
}

internal fun writeJarOfFurtherRuleSet(jar: Path): Path {
    FileSystems.newFileSystem(URI("jar:${jar.toUri()}"), mapOf("create" to "true")).use { files ->
        fun write(path: String, text: String) = files.getPath(path).createParentDirectories().writeText(text)
        write("/META-INF/services/${RuleSetProvider::class.java.name}", FurtherRuleSet::class.java.name)
        write("/config/config.yml", "further:\n  NoFunctions:\n    active: true\n")
    }
    return jar
}
