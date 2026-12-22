import dev.marzahn.conventions.gradle.RELEASE_BUILD_TYPE
import dev.marzahn.conventions.gradle.SMOKE_BUILD_TYPE
import dev.marzahn.conventions.gradle.copyReleaseInto
import dev.marzahn.conventions.gradle.settings

plugins {
    id("com.android.application")
}

private val smoke = android.buildTypes.create(SMOKE_BUILD_TYPE) {
    initWith(android.buildTypes.getByName(RELEASE_BUILD_TYPE))
}
private val settingsBeforeBuildScript = smoke.settings()

androidComponents.finalizeDsl { it.copyReleaseInto(smoke, settingsBeforeBuildScript) }
