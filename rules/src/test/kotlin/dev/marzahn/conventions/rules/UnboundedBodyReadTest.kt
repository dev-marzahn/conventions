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
    fun `whole-body reads are reported and reads with a limit are not`() {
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

        assertEquals(
            listOf(
                "response.bodyAsText(),",
                "response.bodyAsBytes(),",
                "response.readRawBytes(),",
                "response.readBytes(),",
                "response.bodyAsChannel().toByteArray(),",
                "response.bodyAsChannel().readRemaining(),",
                "response.bodyAsChannel().readBuffer(),",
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
}
