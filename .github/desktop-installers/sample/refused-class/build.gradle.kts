import java.lang.classfile.ClassFile
import java.lang.constant.ClassDesc
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(conventions.plugins.kotlin.jvm)
    alias(conventions.plugins.kotlin.compose)
    alias(conventions.plugins.compose.multiplatform)
}

dependencies {
    implementation(project(":"))
}

abstract class ClassWithAnInterfaceAsSuperclass : DefaultTask() {
    @get:Input
    abstract val className: Property<String>

    @get:OutputDirectory
    abstract val classes: DirectoryProperty

    @TaskAction
    fun write() {
        val file = classes.file(className.get().replace('.', '/') + ".class").get().asFile
        file.parentFile.mkdirs()
        ClassFile.of().buildTo(file.toPath(), ClassDesc.of(className.get())) {
            it.withSuperclass(ClassDesc.of("java.lang.Runnable"))
        }
    }
}

val refusedClass = tasks.register<ClassWithAnInterfaceAsSuperclass>("refusedClass") {
    className = "dev.marzahn.conventions.desktopinstallers.RefusedClass"
    classes = layout.buildDirectory.dir("refused-class")
}

sourceSets.main {
    output.dir(refusedClass)
}

compose.desktop {
    application {
        mainClass = "dev.marzahn.conventions.desktopinstallers.SampleKt"
        jvmArgs("-Dsample.version=${providers.gradleProperty("conventionsVersion").get()}")
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Deb)
            packageName = "Sample"
            packageVersion = providers.gradleProperty("conventionsPackageVersion").get()
            modules("java.instrument")
        }
    }
}
