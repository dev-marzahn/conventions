package dev.marzahn.conventions.buildlogic

import org.gradle.api.Task

fun Task.skipUntilInputsChange() {
    val passed = project.layout.buildDirectory.file("$name/passed")
    outputs.file(passed)
    doLast { passed.get().asFile.writeText("passed\n") }
}
