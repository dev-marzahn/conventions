package dev.marzahn.conventions.rules

import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpStatusCode
import io.ktor.util.Attributes
import io.ktor.utils.io.ByteReadChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.io.Source
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class UnboundedBodyReadTest {
    @get:Rule val project = TemporaryFolder()

    @Test
    fun `whole-body reads are reported in main sources and reads with a limit are not`() {
        bodyReadSources()

        assertEquals(
            listOf(
                "suspend fun moduleEndingInTest(response: HttpResponse) = response.bodyAsText()",
                "response.bodyAsText(),",
                "response.bodyAsBytes(),",
                "response.readRawBytes(),",
                "response.readBytes(),",
                "response.bodyAsChannel().toByteArray(),",
                "response.bodyAsChannel().readRemaining(),",
                "response.bodyAsChannel().readBuffer(),",
                "suspend fun packageNamedTest(response: HttpResponse) = response.bodyAsText()",
            ),
            project.findings(
                "ForbiddenMethodCall",
                HttpResponse::class.java,
                ByteReadChannel::class.java,
                HttpStatusCode::class.java,
                Attributes::class.java,
                Source::class.java,
                CoroutineScope::class.java,
            ),
        )
    }

    private fun bodyReadSources() {
        project.source("main", "Reads", """
            import io.ktor.client.statement.HttpResponse
            import io.ktor.client.statement.bodyAsBytes
            import io.ktor.client.statement.bodyAsChannel
            import io.ktor.client.statement.bodyAsText
            import io.ktor.client.statement.readBytes
            import io.ktor.client.statement.readRawBytes
            import io.ktor.utils.io.readBuffer
            import io.ktor.utils.io.readRemaining
            import io.ktor.utils.io.toByteArray
            import kotlinx.io.readByteArray

            const val MAX = 1_000_000L

            suspend fun reads(response: HttpResponse): List<Any> = listOf(
                response.bodyAsText(),
                response.bodyAsBytes(),
                response.readRawBytes(),
                response.readBytes(),
                response.bodyAsChannel().toByteArray(),
                response.bodyAsChannel().readRemaining(),
                response.bodyAsChannel().readBuffer(),
                response.readBytes(16),
                response.bodyAsChannel().readRemaining(MAX).readByteArray(),
                response.bodyAsChannel().readBuffer(MAX.toInt()).readByteArray(),
                "text".toByteArray(),
            )
        """)
        project.source("main", "app/test/Client", """
            package app.test
            import io.ktor.client.statement.HttpResponse
            import io.ktor.client.statement.bodyAsText
            suspend fun packageNamedTest(response: HttpResponse) = response.bodyAsText()
        """)
        project.source("main", "Client", """
            import io.ktor.client.statement.HttpResponse
            import io.ktor.client.statement.bodyAsText
            suspend fun moduleEndingInTest(response: HttpResponse) = response.bodyAsText()
        """, module = "clientTest")
        project.source("test", "UnitReadsTest", """
            import io.ktor.client.statement.HttpResponse
            import io.ktor.client.statement.bodyAsText
            suspend fun unitRead(response: HttpResponse) = response.bodyAsText()
        """)
        project.source("jvmTest", "ReadsTest", """
            import io.ktor.client.statement.HttpResponse
            import io.ktor.client.statement.bodyAsText
            suspend fun read(response: HttpResponse) = response.bodyAsText()
        """)
        project.source("androidTest", "AndroidReadsTest", """
            import io.ktor.client.statement.HttpResponse
            import io.ktor.client.statement.bodyAsText
            suspend fun androidRead(response: HttpResponse) = response.bodyAsText()
        """)
    }
}
