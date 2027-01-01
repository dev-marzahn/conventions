package dev.marzahn.conventions.toolchain.detekt

import dev.detekt.tooling.api.DetektCli
import dev.detekt.tooling.api.IssuesFound
import java.io.PrintWriter
import java.lang.management.ManagementFactory
import java.net.URL
import java.net.URLClassLoader
import java.util.spi.ToolProvider
import javax.management.ObjectName
import javax.management.loading.PrivateClassLoader

private const val FOUND_NOTHING = 0
private const val FOUND_PROBLEMS = 1

class DetektTool : ToolProvider {
    override fun name(): String = "detekt"

    override fun run(out: PrintWriter, err: PrintWriter, vararg args: String): Int =
        when (val error = DetektCli.load().run(arrayOf(*args), out, err).error) {
            null -> FOUND_NOTHING
            is IssuesFound -> FOUND_PROBLEMS
            else -> throw error
        }
}

internal fun ToolProvider.findsProblems(arguments: List<String>): Boolean =
    run(System.out, System.err, *arguments.toTypedArray()) == FOUND_PROBLEMS

internal fun detektLoadedOncePerProcess(): ToolProvider {
    val loaderOfThisTask = DetektTool::class.java.classLoader as URLClassLoader
    return detektLoadedOnceFrom(loaderOfThisTask.urLs.toList())
}

interface SharedClassLoaderMBean

class SharedClassLoader(classpath: List<URL>) :
    URLClassLoader("detekt", classpath.toTypedArray(), getPlatformClassLoader()),
    SharedClassLoaderMBean,
    PrivateClassLoader

internal fun detektLoadedOnceFrom(classpath: List<URL>): ToolProvider {
    val sharedByAllTasks = ManagementFactory.getPlatformMBeanServer()
    val name = ObjectName("detekt", "classpath", ObjectName.quote(classpath.joinToString()))
    val loader = synchronized(sharedByAllTasks) {
        if (!sharedByAllTasks.isRegistered(name)) sharedByAllTasks.registerMBean(SharedClassLoader(classpath), name)
        sharedByAllTasks.getClassLoader(name)
    }
    return loader.loadClass(DetektTool::class.java.name).getDeclaredConstructor().newInstance() as ToolProvider
}
