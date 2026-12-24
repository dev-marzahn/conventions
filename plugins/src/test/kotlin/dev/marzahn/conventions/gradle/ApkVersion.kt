package dev.marzahn.conventions.gradle

import java.io.File
import kotlin.test.assertEquals

private val PACKAGE_VERSION = Regex("""versionCode='(\d*)' versionName='([^']*)'""")

internal fun versionIn(apk: File): AppVersion {
    val aapt = androidBuildTool(if (isWindows()) "aapt2.exe" else "aapt2")
    val badging = exec(aapt.absolutePath, "dump", "badging", apk.absolutePath)
    assertEquals(0, badging.exitCode, badging.output)
    val (code, name) = requireNotNull(PACKAGE_VERSION.find(badging.output)) { badging.output }.destructured
    return AppVersion(name, code.toInt())
}
