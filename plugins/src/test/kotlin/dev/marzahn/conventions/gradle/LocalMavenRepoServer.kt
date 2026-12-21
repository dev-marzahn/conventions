package dev.marzahn.conventions.gradle

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

internal class LocalMavenRepoServer(
    private val repoRoot: File,
    private val pathPrefix: String,
    private val signer: TestPgpSigner?,
) : AutoCloseable {
    private val requests = CopyOnWriteArrayList<String>()
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            val requestPath = exchange.requestURI.path
            requests.add(requestPath)
            val relative = requestPath.removePrefix(pathPrefix).removePrefix("/")
            val target = repoRoot.resolve(relative).normalize()
            if (target.startsWith(repoRoot.normalize()) && target.isFile) {
                val bytes = target.readBytes()
                exchange.sendResponseHeaders(HTTP_OK, bytes.size.toLong())
                if (exchange.requestMethod != "HEAD") {
                    exchange.responseBody.use { it.write(bytes) }
                } else {
                    exchange.responseBody.close()
                }
            } else {
                exchange.sendResponseHeaders(HTTP_NOT_FOUND, -1)
                exchange.responseBody.close()
            }
        }
        start()
    }

    val url: String = "http://127.0.0.1:${server.address.port}$pathPrefix"

    val requestedPaths: List<String>
        get() = requests.toList()

    fun stageVersion(sourceVersion: String, targetVersion: String = sourceVersion) {
        val mavenLocalRoot = File(mavenLocalRepository(), GROUP_PATH)
        MODULES.forEach { (module, extension) ->
            val sourceDir = mavenLocalRoot.resolve("$module/$sourceVersion")
            check(sourceDir.isDirectory) { "Missing published module $module:$sourceVersion at $sourceDir" }
            val targetDir = repoRoot.resolve("$GROUP_PATH/$module/$targetVersion").apply { mkdirs() }
            val files = listOf(
                stageMetadata(sourceDir, targetDir, module, "pom", sourceVersion, targetVersion),
                stageMetadata(sourceDir, targetDir, module, "module", sourceVersion, targetVersion),
                stageBinary(
                    sourceDir = sourceDir,
                    targetDir = targetDir,
                    sourceName = "$module-$sourceVersion.$extension",
                    targetName = "$module-$targetVersion.$extension",
                ),
            )
            if (signer != null) {
                files.forEach(signer::signFile)
            }
        }
    }

    fun tamperArtifact(module: String, version: String, extension: String) {
        artifactFile(module, version, extension).appendBytes(byteArrayOf(0x0A))
    }

    fun deleteSignature(module: String, version: String, extension: String) {
        val signature = artifactFile(module, version, "$extension.asc")
        check(signature.delete()) { "Could not delete $signature" }
    }

    fun clearRequests() {
        requests.clear()
    }

    override fun close() {
        server.stop(0)
    }

    private fun artifactFile(module: String, version: String, suffix: String): File =
        repoRoot.resolve("$GROUP_PATH/$module/$version/$module-$version.$suffix")

    private fun stageMetadata(
        sourceDir: File,
        targetDir: File,
        module: String,
        extension: String,
        sourceVersion: String,
        targetVersion: String,
    ): File {
        val raw = sourceDir.resolve("$module-$sourceVersion.$extension").readText()
        val rewritten = if (sourceVersion == targetVersion) {
            raw
        } else {
            raw
                .replace("<version>$sourceVersion</version>", "<version>$targetVersion</version>")
                .replace(""""version": "$sourceVersion"""", """"version": "$targetVersion"""")
                .replace(""""$module-$sourceVersion.""", """"$module-$targetVersion.""")
        }
        return targetDir.resolve("$module-$targetVersion.$extension").apply { writeText(rewritten) }
    }

    private fun stageBinary(sourceDir: File, targetDir: File, sourceName: String, targetName: String): File =
        sourceDir.resolve(sourceName).copyTo(targetDir.resolve(targetName), overwrite = true)

    companion object {
        const val UNREACHABLE_URL = "http://unreachable.conventions.invalid"
        private const val HTTP_OK = 200
        private const val HTTP_NOT_FOUND = 404
        private val GROUP_PATH = CONVENTIONS_GROUP.replace('.', '/')
        private val MODULES = listOf(
            "catalog" to "toml",
            "plugins" to "jar",
            "rules" to "jar",
            "testing" to "jar",
        )

        private fun mavenLocalRepository(): File =
            File(
                requireNotNull(System.getProperty("conventions.mavenLocal")) {
                    "System property conventions.mavenLocal is unset: run through ./gradlew :plugins:test."
                },
            )
    }
}
