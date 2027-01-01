val catalog = versionCatalogs.named("conventions")
val platformAliases = setOf("junit.bom")
val libraryAliases = catalog.libraryAliases
val libraries = libraryAliases.associateWith { catalog.findLibrary(it).get().get() }
val (pinnedLibraries, managedLibraries) = libraries.values.partition { it.version != null }
val plugins = catalog.pluginAliases.map { catalog.findPlugin(it).get().get() }

val unknownPlatforms = platformAliases - libraryAliases.toSet()
check(unknownPlatforms.isEmpty()) { "Platform aliases missing from the catalog: $unknownPlatforms" }

fun pom(coordinates: String) = dependencies.create("$coordinates@pom")

val publishedPoms = configurations.detachedConfiguration(
    *(
        pinnedLibraries.map { pom("${it.module}:${it.version}") } +
            plugins.map { pom("${it.pluginId}:${it.pluginId}.gradle.plugin:${it.version.requiredVersion}") }
        ).toTypedArray(),
)

val platformManagedPoms = configurations.detachedConfiguration(
    *(
        platformAliases.map { dependencies.platform(libraries.getValue(it)) } +
            managedLibraries.map { pom(it.module.toString()) }
        ).toTypedArray(),
)

val managedAliasesByModule = libraries
    .filterValues { it.version == null }
    .entries.associate { (alias, library) -> library.module.toString() to alias }

tasks.wrapper {
    gradleVersion = conventions.versions.gradle.get()
}

tasks.register("resolveCatalog") {
    description = "Resolves every library and plugin alias of the published catalog."
    inputs.files(publishedPoms.incoming.files)
    val platformManagedGraph = platformManagedPoms.incoming.resolutionResult.rootComponent
    val aliasCount = libraries.size + plugins.size
    doLast {
        val aliasesWithoutVersion = platformManagedGraph.get().dependencies
            .filterIsInstance<UnresolvedDependencyResult>()
            .map { it.requested }
            .map { selector ->
                val module = (selector as? ModuleComponentSelector)?.moduleIdentifier?.toString()
                managedAliasesByModule[module] ?: selector.displayName
            }
        check(aliasesWithoutVersion.isEmpty()) {
            "No platform in platformAliases gives these version-less aliases a version: $aliasesWithoutVersion. " +
                "Add the catalog alias of the BOM that manages them to platformAliases."
        }
        logger.lifecycle("Resolved all $aliasCount aliases.")
    }
}

tasks.register("checkJunitPlatformVersion") {
    description = "Checks that the catalog's junit-platform is the version its JUnit BOM gives the JUnit Platform."
    val junitBom = conventions.junit.bom.get().toString()
    val launcher = conventions.junit.platform.launcher.get().module
    val catalogVersion = conventions.versions.junit.platform
    val bomVersion = platformManagedPoms.incoming.resolutionResult.rootComponent.map { root ->
        root.dependencies
            .filterIsInstance<ResolvedDependencyResult>()
            .mapNotNull { it.selected.moduleVersion }
            .single { it.module == launcher }
            .version
    }
    doLast {
        check(catalogVersion.get() == bomVersion.get()) {
            "The catalog's version junit-platform is ${catalogVersion.get()}, but $junitBom gives the JUnit " +
                "Platform ${bomVersion.get()}. Set junit-platform to ${bomVersion.get()} in " +
                "catalog/conventions.versions.toml."
        }
        logger.lifecycle("The version junit-platform is ${catalogVersion.get()}, as in $junitBom.")
    }
}

tasks.register("checkWrapperVersion") {
    description = "Checks that the wrapper task takes the Gradle version the catalog publishes."
    val expected = providers.gradleProperty("expectedGradleVersion")
    val wrapperVersion = tasks.wrapper.map { it.gradleVersion }
    doLast {
        val wanted = expected.orNull
            ?: error("Pass the Gradle version gradle-version.txt holds: -PexpectedGradleVersion=<version>.")
        check(wrapperVersion.get() == wanted) {
            "The wrapper takes Gradle ${wrapperVersion.get()} from the catalog, but gradle-version.txt holds $wanted."
        }
        logger.lifecycle("The wrapper takes Gradle $wanted from the catalog.")
    }
}
