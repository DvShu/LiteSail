package com.joel.litesail.browser

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URISyntaxException

private val htmlTypes = setOf("text/html", "application/xhtml+xml")

internal fun unexpectedDownloadPage(requestedType: String?, receivedType: String?, disposition: String?): Boolean {
    val actual = receivedType?.substringBefore(';')?.trim()?.lowercase()
    val expected = requestedType?.substringBefore(';')?.trim()?.lowercase()
    return actual in htmlTypes && expected !in htmlTypes &&
        !disposition?.substringBefore(';')?.trim().equals("attachment", ignoreCase = true)
}

internal fun browserDownloadUri(url: String?): URI? = try {
    url?.let(::URI)?.takeIf { BrowserAddress.isWebScheme(it.scheme?.lowercase()) &&
        it.host != null && it.userInfo == null && it.port in -1..65535 }
} catch (_: URISyntaxException) {
    null
}

internal fun URI.downloadOrigin(): URI {
    val scheme = scheme.lowercase()
    val defaultPort = if (scheme == "https") 443 else 80
    return URI(scheme, null, host.lowercase(), if (port == defaultPort) -1 else port, null, null, null)
}

internal fun streamSessionDownload(
    url: URI,
    userAgent: String?,
    cookieFor: (String) -> String?,
    openConnection: (URI) -> HttpURLConnection = { it.toURL().openConnection() as HttpURLConnection },
    consume: (URI, String?, String?, Long, InputStream) -> Unit
) {
    val origin = url.downloadOrigin()
    var current = url
    var canSendCookies = true
    repeat(11) {
        val connection = openConnection(current)
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Accept-Encoding", "identity")
            userAgent?.takeIf(String::isNotBlank)?.let { connection.setRequestProperty("User-Agent", it) }
            // Once a redirect leaves the original origin, all further hops are credential-free.
            canSendCookies = canSendCookies && current.downloadOrigin() == origin
            if (canSendCookies) {
                cookieFor(current.toString())?.takeIf(String::isNotBlank)
                    ?.let { connection.setRequestProperty("Cookie", it) }
            }
            val status = connection.responseCode
            if (status in listOf(301, 302, 303, 307, 308)) {
                val location = connection.getHeaderField("Location") ?: throw IOException("Missing redirect URL")
                current = browserDownloadUri(current.resolve(location).toString())
                    ?: throw IOException("Unsupported redirect URL")
                return@repeat
            }
            if (status !in 200..299 || status == 206) throw IOException("Download HTTP status $status")
            connection.inputStream.use { stream ->
                consume(current, connection.getHeaderField("Content-Disposition"), connection.contentType,
                    connection.contentLengthLong, stream)
            }
            return
        } finally {
            connection.disconnect()
        }
    }
    throw IOException("Too many download redirects")
}
