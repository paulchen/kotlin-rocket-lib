package at.rueckgr.kotlin.rocketbot

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import java.io.IOException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AttachmentDownloadServiceTest {
    private val originalHost = Bot.host
    private val originalUserId = Bot.userId
    private val originalAuthToken = Bot.authToken
    private val relativePath = "/file-upload/id/My%20File.bin?name=a%2Bb"
    private val fileContent = byteArrayOf(0, 1, 127, -128, -1)

    @BeforeTest
    fun setUpSession() {
        Bot.host = "chat.example.org"
        Bot.userId = "test-user"
        Bot.authToken = "test-token"
    }

    @AfterTest
    fun restoreSession() {
        Bot.host = originalHost
        Bot.userId = originalUserId
        Bot.authToken = originalAuthToken
    }

    @Test
    fun `downloads binary contents with current auth headers and deletes the file after use`() {
        val tokens = mutableListOf<String?>()
        val service = service { request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("https://chat.example.org$relativePath", request.url.toString())
            assertEquals("test-user", request.headers["X-User-Id"])
            tokens.add(request.headers["X-Auth-Token"])
            respond(fileContent)
        }

        val path = service.download(relativePath).use {
            assertContentEquals(fileContent, Files.readAllBytes(it.path))
            it.path
        }
        assertTrue(Files.notExists(path))

        Bot.authToken = "renewed-token"
        service.download(relativePath).use {
            assertContentEquals(fileContent, Files.readAllBytes(it.path))
        }
        assertEquals(listOf<String?>("test-token", "renewed-token"), tokens)
    }

    @Test
    fun `use deletes the file when processing throws`() {
        val service = service { respond(fileContent) }
        val processingFailure = IllegalStateException("processing failed")
        val attachment = service.download(relativePath)

        val failure = assertFailsWith<IllegalStateException> {
            attachment.use {
                assertContentEquals(fileContent, Files.readAllBytes(it.path))
                throw processingFailure
            }
        }
        assertSame(processingFailure, failure)
        assertTrue(Files.notExists(attachment.path))
    }

    @Test
    fun `follows a relative redirect on Rocket Chat with auth headers`() {
        val requestedUrls = mutableListOf<String>()
        val redirectedPath = "/file-upload/next/Redirected%20File.bin?name=c%2Bd"
        val service = service { request ->
            requestedUrls.add(request.url.toString())
            assertEquals("test-user", request.headers["X-User-Id"])
            assertEquals("test-token", request.headers["X-Auth-Token"])
            if (requestedUrls.size == 1) {
                respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, redirectedPath))
            } else {
                respond(fileContent)
            }
        }

        service.download(relativePath).use {
            assertContentEquals(fileContent, Files.readAllBytes(it.path))
        }
        assertEquals(
            listOf("https://chat.example.org$relativePath", "https://chat.example.org$redirectedPath"),
            requestedUrls,
        )
    }

    @Test
    fun `rejects redirects outside the Rocket Chat HTTPS origin before making another request`() {
        val targets = listOf(
            "https://storage.example.org/attachment.bin",
            "http://chat.example.org/attachment.bin",
            "https://chat.example.org:8443/attachment.bin",
        )
        for (target in targets) {
            val requestedUrls = mutableListOf<String>()
            val service = service { request ->
                requestedUrls.add(request.url.toString())
                respond("", HttpStatusCode.TemporaryRedirect, headersOf(HttpHeaders.Location, target))
            }

            assertFailsWith<IOException> { service.download(relativePath).close() }
            assertEquals(listOf("https://chat.example.org$relativePath"), requestedUrls)
        }
    }

    @Test
    fun `rejects non-relative paths and missing login before making a request`() {
        val service = service { error("Unexpected HTTP request") }
        for (path in listOf("", "https://storage.example.org/file", "//storage.example.org/file")) {
            assertFailsWith<IllegalArgumentException> { service.download(path).close() }
        }

        Bot.authToken = null
        assertFailsWith<IllegalStateException> { service.download(relativePath).close() }
    }

    @Test
    fun `reports forbidden and missing attachments as HTTP failures`() {
        for (status in listOf(HttpStatusCode.Forbidden, HttpStatusCode.NotFound)) {
            val service = service { respond("", status) }

            val failure = assertFailsWith<IOException> { service.download(relativePath).close() }
            assertTrue(failure.message.orEmpty().contains("HTTP ${status.value}"))
        }
    }

    @Test
    fun `fails when the response stream is interrupted`() {
        val failedBody = ByteChannel().also { it.cancel(IOException("response interrupted")) }
        val service = service { respond(failedBody) }

        assertFailsWith<IOException> { service.download(relativePath).close() }
    }

    private fun service(handler: MockRequestHandler) = AttachmentDownloadService { MockEngine(handler) }
}
