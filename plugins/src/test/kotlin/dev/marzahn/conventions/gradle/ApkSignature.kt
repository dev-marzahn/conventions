package dev.marzahn.conventions.gradle

import java.io.File
import kotlin.test.assertContains
import kotlin.test.assertEquals

internal val SIGNING_ENV_VARS = setOf(
    "ANDROID_KEYSTORE_FILE",
    "ANDROID_KEYSTORE_PASSWORD",
    "ANDROID_KEY_ALIAS",
    "ANDROID_KEY_PASSWORD",
)

internal class ProcessOutput(val exitCode: Int, val output: String)

internal fun signingEnvironment(overrides: Map<String, String> = emptyMap()): Map<String, String?> =
    SIGNING_ENV_VARS.associateWith { null } + overrides

internal fun assertApkSignedBy(apk: File, expectedSigner: String) {
    val cert = verifyApk(apk)
    assertEquals(0, cert.exitCode, cert.output)
    assertContains(cert.output, expectedSigner)
}

internal fun verifyApk(apk: File): ProcessOutput =
    exec(apkSigner().absolutePath, "verify", "--print-certs", apk.absolutePath)

internal fun exec(vararg command: String): ProcessOutput {
    val process = ProcessBuilder(*command).redirectErrorStream(true).start()
    val output = process.inputStream.bufferedReader().readText()
    return ProcessOutput(process.waitFor(), output)
}

internal fun isWindows(): Boolean =
    System.getProperty("os.name").startsWith("Windows", ignoreCase = true)

private fun apkSigner(): File {
    val sdkRoot = requireNotNull(System.getenv("ANDROID_HOME")) {
        "ANDROID_HOME is unset."
    }
    val buildTools = File(sdkRoot, "build-tools")
    val executable = if (isWindows()) "apksigner.bat" else "apksigner"
    val signer = buildTools.listFiles()
        ?.filter { it.isDirectory }
        ?.sortedByDescending { it.name }
        ?.map { File(it, executable) }
        ?.firstOrNull { it.isFile }
    return requireNotNull(signer) { "No $executable found under $buildTools" }
}
