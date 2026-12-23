package dev.marzahn.conventions.gradle.selection

import java.util.concurrent.atomic.AtomicBoolean
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.logging.Logging
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters

internal abstract class SlowCheckNotice : BuildService<SlowCheckNotice.Parameters> {
    interface Parameters : BuildServiceParameters {
        val changedBuildFilesFile: RegularFileProperty
    }

    private val logger = Logging.getLogger(SlowCheckNotice::class.java)
    private val given = AtomicBoolean()

    fun giveOncePerBuild() {
        if (given.getAndSet(true)) return
        val buildFiles = parameters.changedBuildFilesFile.get().asFile.readLines()
        if (buildFiles.isNotEmpty()) {
            logger.lifecycle(
                "The build changed (${buildFiles.joinToString()}), so every fast test runs. " +
                    "This may take over a minute.",
            )
        }
    }
}
