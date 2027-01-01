package dev.marzahn.conventions.toolchain.version

import java.nio.file.Path
import kotlin.io.path.createParentDirectories
import kotlin.io.path.writeLines
import org.jetbrains.amper.plugins.ExecutionAvoidance
import org.jetbrains.amper.plugins.Output
import org.jetbrains.amper.plugins.TaskAction

@TaskAction(executionAvoidance = ExecutionAvoidance.Disabled)
fun writePackageVersion(@Output versionFile: Path) {
    val version = AppVersion.ofBuild()
    versionFile.createParentDirectories().writeLines(
        listOfNotNull(
            "versionName=${version.name}",
            "versionCode=${version.code}",
            version.desktop?.let { "desktopVersion=$it" },
        ),
    )
}
