package at.rueckgr.kotlin.rocketbot

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.copyTo
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

class AttachmentDownloadService internal constructor(
    private val httpEngineFactory: () -> HttpClientEngine,
) {
    constructor() : this({ CIO.create() })

    /**
     * Downloads an attachment from the current Rocket.Chat session to a temporary file.
     * Use [use] to delete the temporary file when processing finishes.
     */
    fun download(relativePath: String): DownloadedAttachment {
        val url = resolveUrl(relativePath)
        val userId = Bot.userId?.takeIf { it.isNotBlank() }
        val authToken = Bot.authToken?.takeIf { it.isNotBlank() }
        check(userId != null && authToken != null) { "Rocket.Chat bot is not logged in" }

        val attachment = DownloadedAttachment(Files.createTempFile("rocket-chat-attachment-", ".tmp"))
        try {
            runBlocking {
                httpEngineFactory().use { engine ->
                    HttpClient(engine) { followRedirects = false }.use { client ->
                        downloadTo(client, url, userId, authToken, attachment.path)
                    }
                }
            }
            return attachment
        }
        catch (failure: Throwable) {
            runCatching { attachment.close() }.onFailure(failure::addSuppressed)
            throw failure
        }
    }

    private suspend fun downloadTo(client: HttpClient, url: URI, userId: String, authToken: String, target: Path) {
        val rocketChatOrigin = checkNotNull(url.httpsOrigin()) { "Expected a valid Rocket.Chat HTTPS origin" }
        var currentUrl = url
        var redirects = 0
        while (true) {
            val redirect = client.prepareGet(currentUrl.toASCIIString()) {
                header("X-User-Id", userId)
                header("X-Auth-Token", authToken)
            }.execute { response ->
                when (response.status) {
                    HttpStatusCode.OK -> {
                        withContext(Dispatchers.IO) {
                            Files.newByteChannel(target, StandardOpenOption.WRITE).use { output ->
                                response.bodyAsChannel().copyTo(output)
                            }
                        }
                        null
                    }
                    in redirectStatuses -> {
                        if (redirects == maxRedirects) {
                            throw IOException("Too many attachment download redirects")
                        }
                        resolveRedirect(currentUrl, response.headers[HttpHeaders.Location], rocketChatOrigin)
                    }
                    else -> throw IOException("Attachment download failed (HTTP ${response.status.value})")
                }
            } ?: return
            currentUrl = redirect
            redirects++
        }
    }

    private fun resolveRedirect(currentUrl: URI, location: String?, rocketChatOrigin: URI): URI {
        if (location.isNullOrBlank()) {
            throw IOException("Attachment redirect has no Location header")
        }
        val target = try {
            // URI.resolve drops the last path segment for query-only references.
            if (location.startsWith("?")) {
                URI.create(currentUrl.toASCIIString().substringBefore('#').substringBefore('?') + location)
            }
            else {
                currentUrl.resolve(location)
            }
        }
        catch (_: IllegalArgumentException) {
            throw IOException("Attachment redirect has an invalid Location header")
        }
        if (target.httpsOrigin() != rocketChatOrigin) {
            throw IOException("Attachment redirect leaves the Rocket.Chat HTTPS origin")
        }
        return target
    }

    internal fun resolveUrl(relativePath: String): URI {
        val path = URI.create(relativePath)
        require(!path.isAbsolute && !relativePath.startsWith("//") && !path.rawPath.isNullOrEmpty()) {
            "Expected a relative Rocket.Chat attachment path"
        }

        val host = Bot.host
        check(host.isNotBlank()) { "Rocket.Chat host is not configured" }
        val baseUrl = URI.create("https://$host")
        check(baseUrl.host != null && baseUrl.rawAuthority == host && baseUrl.rawUserInfo == null) {
            "Expected a Rocket.Chat hostname with an optional port"
        }

        return baseUrl.resolve(path)
    }

    private fun URI.httpsOrigin(): URI? {
        val hostname = host ?: return null
        if (!scheme.equals("https", ignoreCase = true) || rawUserInfo != null || port !in -1..65535) {
            return null
        }
        return URI("https", null, hostname, if (port == 443) -1 else port, null, null, null)
    }

    private companion object {
        const val maxRedirects = 5
        val redirectStatuses = setOf(
            HttpStatusCode.MovedPermanently,
            HttpStatusCode.Found,
            HttpStatusCode.SeeOther,
            HttpStatusCode.TemporaryRedirect,
            HttpStatusCode.PermanentRedirect,
        )
    }
}

/** Owns a temporary attachment file and deletes it when closed. */
class DownloadedAttachment internal constructor(val path: Path) : AutoCloseable {
    override fun close() {
        Files.deleteIfExists(path)
    }
}
