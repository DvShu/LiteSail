package com.joel.litesail.browser

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList

class BrowserDownloadNetworkTest {
    @Test
    fun rejectsAnUnexpectedLoginPageButAllowsHtmlDownloads() {
        assertTrue(unexpectedDownloadPage("application/pdf", "text/html; charset=utf-8", null))
        assertTrue(unexpectedDownloadPage(null, "application/xhtml+xml", "inline"))
        assertFalse(unexpectedDownloadPage("text/html", "text/html", null))
        assertFalse(unexpectedDownloadPage(null, "text/html", "attachment; filename=report.html"))
        assertFalse(unexpectedDownloadPage("application/pdf", "application/pdf", null))
    }

    @Test
    fun redirectsRefreshSameOriginCookiesAndDropThemAfterLeavingOrigin() {
        val requests = CopyOnWriteArrayList<Pair<String, String?>>()
        val first = server()
        val second = server()
        try {
            val firstOrigin = "http://127.0.0.1:${first.address.port}"
            val secondOrigin = "http://127.0.0.1:${second.address.port}"
            first.createContext("/begin") { request -> request.redirect(requests, "/same-origin") }
            first.createContext("/same-origin") { request -> request.redirect(requests, "$secondOrigin/other") }
            second.createContext("/other") { request -> request.redirect(requests, "$firstOrigin/file") }
            first.createContext("/file") { request ->
                requests.add(request.requestURI.path to request.requestHeaders.getFirst("Cookie"))
                val data = "download body".toByteArray()
                request.responseHeaders.add("Content-Type", "text/plain")
                request.sendResponseHeaders(200, data.size.toLong())
                request.responseBody.use { it.write(data) }
            }
            first.start()
            second.start()

            streamSessionDownload(URI("$firstOrigin/begin"), "test", { url ->
                "session=" + URI(url).path.substringAfterLast('/')
            }) { url, _, type, length, input ->
                assertEquals(URI("$firstOrigin/file"), url)
                assertEquals("text/plain", type)
                assertEquals(13L, length)
                assertEquals("download body", input.reader().readText())
            }

            assertEquals(
                listOf("/begin" to "session=begin", "/same-origin" to "session=same-origin",
                    "/other" to null, "/file" to null),
                requests
            )
        } finally {
            first.stop(0)
            second.stop(0)
        }
    }

    @Test
    fun comparesDefaultPortsAndRejectsUrlsWithCredentials() {
        assertEquals(URI("https://example.org"), browserDownloadUri("HTTPS://EXAMPLE.ORG:443/file")?.downloadOrigin())
        assertEquals(URI("https://example.org:444"), browserDownloadUri("https://example.org:444/file")?.downloadOrigin())
        assertNull(browserDownloadUri("https://example.org@other.example/file"))
        assertNull(browserDownloadUri("file:///tmp/file"))
    }

    private fun server(): HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

    private fun HttpExchange.redirect(requests: MutableList<Pair<String, String?>>, location: String) {
        requests.add(requestURI.path to requestHeaders.getFirst("Cookie"))
        responseHeaders.add("Location", location)
        sendResponseHeaders(302, -1)
        close()
    }
}
