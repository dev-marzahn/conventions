package dev.marzahn.conventions.gradle

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.execution.TaskExecutionGraph
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.withType
import org.gradle.language.base.plugins.LifecycleBasePlugin

internal fun Project.removeFromCheck(taskName: String) {
    plugins.withType<LifecycleBasePlugin> {
        val check = tasks.named(LifecycleBasePlugin.CHECK_TASK_NAME)
        check.configure {
            setDependsOn(dependsOn.filterNot { it.isTaskNamed(taskName) })
        }
        gradle.taskGraph.whenReady {
            failIfCheckStillRuns(check.get(), taskName)
        }
    }
}

private fun TaskExecutionGraph.failIfCheckStillRuns(check: Task, taskName: String) {
    if (!hasTask(check)) return
    val reachable = dependenciesOf(check)
    val kept = reachable.firstOrNull { it.project == check.project && it.name == taskName } ?: return
    throw GradleException(
        "${kept.path} is wired into ${check.path} in a way the conventions cannot remove; " +
            "it runs only when asked for by name.",
    )
}

private fun TaskExecutionGraph.dependenciesOf(task: Task): Set<Task> {
    val seen = mutableSetOf<Task>()
    val pending = ArrayDeque(getDependencies(task))
    while (pending.isNotEmpty()) {
        val next = pending.removeFirst()
        if (seen.add(next)) pending.addAll(getDependencies(next))
    }
    return seen
}

private fun Any.isTaskNamed(name: String): Boolean =
    when (this) {
        is TaskProvider<*> -> this.name == name
        is Task -> this.name == name
        is String -> this == name
        else -> false
    }
