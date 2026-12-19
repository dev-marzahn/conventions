package dev.marzahn.conventions.buildlogic

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import org.w3c.dom.Element

@DisableCachingByDefault(because = "Reading a few POMs is cheaper than a cache lookup.")
abstract class CheckPomLicense : DefaultTask() {
    @get:Input
    abstract val license: Property<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.ABSOLUTE)
    abstract val poms: ConfigurableFileCollection

    @TaskAction
    fun check() {
        val expected = listOf(license.get())
        val mislicensed = poms.files.associateWith(::declaredLicenses).filterValues { it != expected }
        if (mislicensed.isNotEmpty()) {
            val lines = mislicensed.entries.joinToString("\n") { (pom, licenses) -> "$pom declares $licenses" }
            throw GradleException("Every published POM must declare $expected alone:\n$lines")
        }
    }

    private fun declaredLicenses(pom: File): List<String> {
        val licenses = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(pom)
            .getElementsByTagName("license")
        return (0 until licenses.length).map { index ->
            (licenses.item(index) as Element).getElementsByTagName("name").item(0)?.textContent.orEmpty()
        }
    }
}
