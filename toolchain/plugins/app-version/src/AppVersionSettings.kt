package dev.marzahn.conventions.toolchain.version

import org.jetbrains.amper.plugins.Configurable

@Configurable
interface AppVersionSettings {
    val generateCode: Boolean get() = true
}
