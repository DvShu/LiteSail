package com.joel.litesail.browser

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.URLUtil
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebView
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.joel.litesail.R
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors

internal class BrowserBlobDownloads(context: Context) : AutoCloseable {
    private val app = context.applicationContext
    private val storage = BrowserSavedDownloads(app)
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val pending = ArrayDeque<Request>()
    private var active: Transfer? = null

    fun prepare(view: WebView) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(view, captureDownload, setOf("*"))
        }
    }

    fun start(view: WebView, pageUrl: String?, blobUrl: String, disposition: String?, mimeType: String?) {
        val origin = browserDownloadUri(pageUrl)?.downloadOrigin()
        val blobOrigin = browserDownloadUri(blobUrl.substringAfter(':'))?.downloadOrigin()
        if (origin == null || origin != blobOrigin) {
            message(R.string.download_unsupported_url)
            return
        }
        val waiting = active != null || pending.isNotEmpty()
        val request = Request(view, Uri.parse(origin.toString()), disposition, mimeType)
        pending.addLast(request)
        handler.postDelayed(request.prepareTimeout, TIMEOUT)
        try {
            // Reserve the response now, while the page's object URL is still usable.
            view.evaluateJavascript(script(blobUrl, request.token)) { installed ->
                finishPreparation(request, installed == "true")
            }
            if (waiting) message(R.string.download_queued)
        } catch (_: RuntimeException) {
            finishPreparation(request, ready = false)
        }
    }

    private fun finishPreparation(request: Request, ready: Boolean) {
        if (request !in pending) return
        handler.removeCallbacks(request.prepareTimeout)
        request.ready = ready
        if (!ready) {
            pending.remove(request)
            releasePageDownload(request)
            message(R.string.download_history_failed)
        }
        startNext()
    }

    private fun startNext() {
        if (active != null) return
        while (pending.firstOrNull()?.ready == true) {
            val request = pending.removeFirst()
            val ports = try {
                request.view.createWebMessageChannel()
            } catch (_: RuntimeException) {
                releasePageDownload(request)
                message(R.string.download_history_failed)
                continue
            }
            val transfer = Transfer(request, ports[0])
            active = transfer
            try {
                transfer.port.setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
                    override fun onMessage(port: WebMessagePort, message: WebMessage) {
                        receive(transfer, message.data)
                    }
                })
                resetTimeout(transfer)
                request.view.postWebMessage(WebMessage(request.token, arrayOf(ports[1])), request.origin)
                return
            } catch (_: RuntimeException) {
                runCatching { ports[1].close() }
                stop(transfer)
                message(R.string.download_history_failed)
            }
        }
    }

    private fun receive(transfer: Transfer, payload: String?) {
        if (active !== transfer) return
        if (transfer.writing || payload == null || payload.length > MAX_MESSAGE_LENGTH) {
            finish(transfer, R.string.download_history_failed)
            return
        }
        transfer.writing = true
        resetTimeout(transfer)
        worker.execute {
            if (transfer.cancelled) return@execute
            val result = try {
                if (transfer.accept(payload)) R.string.download_saved else null
            } catch (_: Exception) {
                R.string.download_history_failed
            }
            handler.post {
                if (active !== transfer) return@post
                if (result != null) {
                    finish(transfer, result)
                } else {
                    transfer.writing = false
                    resetTimeout(transfer)
                    try {
                        transfer.port.postMessage(WebMessage("next"))
                    } catch (_: RuntimeException) {
                        finish(transfer, R.string.download_history_failed)
                    }
                }
            }
        }
    }

    fun cancel() {
        val hadDownloads = active != null || pending.isNotEmpty()
        discardPending()
        active?.let(::stop)
        if (hadDownloads) message(R.string.download_blob_interrupted)
    }

    override fun close() {
        discardPending()
        active?.let(::stop)
        worker.shutdown()
    }

    private fun discardPending() {
        while (pending.isNotEmpty()) {
            val request = pending.removeFirst()
            handler.removeCallbacks(request.prepareTimeout)
            releasePageDownload(request)
        }
    }

    private fun resetTimeout(transfer: Transfer) {
        handler.removeCallbacks(transfer.timeout)
        handler.postDelayed(transfer.timeout, TIMEOUT)
    }

    private fun finish(transfer: Transfer, result: Int) {
        stop(transfer)
        message(result)
        startNext()
    }

    private fun stop(transfer: Transfer) {
        active = null
        transfer.cancelled = true
        handler.removeCallbacks(transfer.timeout)
        runCatching { transfer.port.close() }
        releasePageDownload(transfer.request)
        worker.execute { runCatching { transfer.file?.close() } }
    }

    private fun releasePageDownload(request: Request) {
        val event = JSONObject.quote(RELEASE_EVENT_PREFIX + request.token)
        runCatching { request.view.evaluateJavascript("window.dispatchEvent(new Event($event))", null) }
    }

    private fun message(text: Int) = Toast.makeText(app, text, Toast.LENGTH_SHORT).show()

    private inner class Request(
        val view: WebView,
        val origin: Uri,
        val disposition: String?,
        val mimeType: String?
    ) {
        val token = UUID.randomUUID().toString()
        var ready = false
        val prepareTimeout = Runnable { finishPreparation(this, ready = false) }
    }

    private inner class Transfer(val request: Request, val port: WebMessagePort) {
        val timeout = Runnable { if (active === this) finish(this, R.string.download_blob_interrupted) }
        var writing = false
        @Volatile var cancelled = false

        // File and byte count are confined to the writer.
        var file: BrowserSavedDownloads.PendingFile? = null
        private var remaining = 0L

        fun accept(message: String): Boolean {
            val current = file
            if (current == null) {
                val metadata = JSONObject(message)
                remaining = metadata.getLong("size")
                if (remaining < 0) throw IOException("Invalid Blob size")
                val type = metadata.optString("type").takeIf { it.length in 1..255 } ?: request.mimeType
                val name = metadata.optString("name").takeIf(String::isNotBlank)
                    ?: URLUtil.guessFileName("", request.disposition, type)
                file = storage.create(downloadFileName(name), type)
                return false
            }
            if (message == "end") {
                if (remaining != 0L) throw IOException("Incomplete Blob download")
                current.publish()
                return true
            }
            if (!message.startsWith("data:")) throw IOException("Invalid Blob chunk")
            val bytes = Base64.decode(message.removePrefix("data:"), Base64.DEFAULT)
            if (bytes.isEmpty() || bytes.size > CHUNK_SIZE || bytes.size > remaining) {
                throw IOException("Unexpected Blob chunk size")
            }
            current.output.write(bytes)
            remaining -= bytes.size
            return false
        }
    }

    private companion object {
        const val CHUNK_SIZE = 32 * 1024
        const val MAX_MESSAGE_LENGTH = (CHUNK_SIZE + 2) / 3 * 4 + 5
        const val TIMEOUT = 30_000L
        const val CAPTURE_SLOT = "litesail.blobDownload"
        const val RELEASE_EVENT_PREFIX = "litesail.blobRelease."

        // Keep the suggested name and hold the response before the page can revoke the object URL.
        val captureDownload = """
            (() => {
                if (window !== window.top || !['http:', 'https:'].includes(location.protocol)) return;
                const captures = new Map();
                window[Symbol.for('$CAPTURE_SLOT')] = captures;
                function remember(anchor) {
                    if (!(anchor instanceof HTMLAnchorElement) || !anchor.hasAttribute('download')) return;
                    const url = anchor.href;
                    if (!url.startsWith('blob:') || new URL(url).origin !== location.origin) return;
                    const entries = captures.get(url) ?? [];
                    captures.set(url, entries);
                    const controller = new AbortController();
                    const entry = {
                        name: anchor.download,
                        controller,
                        response: fetch(url, { signal: controller.signal }).catch(() => null),
                        timeout: setTimeout(() => {
                            entries.splice(entries.indexOf(entry), 1);
                            if (!entries.length) captures.delete(url);
                            controller.abort();
                        }, $TIMEOUT)
                    };
                    entries.push(entry);
                }
                window.addEventListener('click', event => {
                    remember(event.composedPath().find(node => node instanceof HTMLAnchorElement));
                }, true);
                const nativeClick = HTMLAnchorElement.prototype.click;
                HTMLAnchorElement.prototype.click = function click() {
                    try {
                        if (this instanceof HTMLAnchorElement && !this.isConnected) remember(this);
                    } catch {
                        // The page's click must still run if the optional capture fails.
                    }
                    return nativeClick.call(this);
                };
            })()
        """.trimIndent()

        fun script(url: String, token: String) = """
            (() => {
                const url = ${JSONObject.quote(url)};
                const token = ${JSONObject.quote(token)};
                const source = new URL(url);
                if (source.protocol !== 'blob:' || source.origin === 'null' || source.origin !== location.origin) {
                    return false;
                }
                const captures = window[Symbol.for('$CAPTURE_SLOT')];
                const entries = captures?.get(url);
                const entry = entries?.shift();
                if (entry) clearTimeout(entry.timeout);
                if (entries?.length === 0) captures.delete(url);
                const controller = entry?.controller ?? new AbortController();
                const { signal } = controller;
                const response = entry?.response ?? fetch(url, { signal }).catch(() => null);
                let port;

                async function connect(event) {
                    if (event.data !== token || event.ports.length !== 1) return;
                    window.removeEventListener('message', connect);
                    port = event.ports[0];
                    const blob = await response.then(value => value?.ok ? value.blob() : null).catch(() => null);
                    if (signal.aborted) return;
                    if (!blob) {
                        port.postMessage('error');
                        return;
                    }
                    let offset = 0;
                    port.onmessage = async ({ data }) => {
                        if (data !== 'next') return;
                        try {
                            if (offset === blob.size) {
                                port.postMessage('end');
                                return;
                            }
                            const bytes = new Uint8Array(await blob.slice(offset, offset + $CHUNK_SIZE).arrayBuffer());
                            if (signal.aborted) return;
                            offset += bytes.byteLength;
                            const encoded = bytes.toBase64?.() ?? btoa(String.fromCharCode(...bytes));
                            port.postMessage('data:' + encoded);
                        } catch {
                            if (!signal.aborted) port.postMessage('error');
                        }
                    };
                    port.postMessage(JSON.stringify({ size: blob.size, type: blob.type, name: entry?.name ?? '' }));
                }
                window.addEventListener('message', connect, { signal });
                window.addEventListener('$RELEASE_EVENT_PREFIX' + token, () => {
                    controller.abort();
                    port?.close();
                }, { once: true });
                return true;
            })()
        """.trimIndent()
    }
}
