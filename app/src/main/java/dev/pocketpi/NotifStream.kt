package dev.pocketpi

import android.content.Context
import android.webkit.CookieManager
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

object NotifStream {

    private const val PROTOCOL = 6

    private const val MAX_FRAME = 64 * 1024

    @Volatile
    private var running = false

    private var worker: Thread? = null

    @Volatile
    private var conn: HttpURLConnection? = null

    /** Start once the server is listening. Safe to call repeatedly. */
    fun start(context: Context) {
        if (running) return
        running = true
        val app = context.applicationContext
        worker = thread(name = "notif-stream", isDaemon = true) {
            var backoff = 1_000L
            while (running) {
                try {
                    listen(app)
                    backoff = 1_000L
                } catch (e: Throwable) {
                    if (running) {
                        Guest.line("notif-stream: ${e.javaClass.simpleName}: ${e.message}; retrying in ${backoff}ms")
                    }
                }
                if (!running) break
                Thread.sleep(backoff)
                backoff = (backoff * 2).coerceAtMost(5_000L)
            }
        }
    }

    fun stop() {
        running = false
        // Disconnect first: the worker is blocked in readLine() on this socket and cannot observe
        // `running` until the read returns. Then join, so a later start() cannot race a straggler
        // and leave two threads reading two streams (each posting duplicate notifications).
        runCatching { conn?.disconnect() }
        conn = null
        val w = worker
        worker = null
        if (w != null && w !== Thread.currentThread()) {
            runCatching { w.join(2_000) }
        }
    }

    /**
     * One connection, held open. The server sends `event: embedder-notify` frames whose data is the
     * same message object the page would have received.
     */
    private fun listen(context: Context) {
        val url = URL("http://127.0.0.1:${Guest.PORT}/api/events?tab=android-notif&p=$PROTOCOL&embedder=notify")
        val c = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            // Long-lived stream, so the timeout is a stall ceiling, not a request timeout: the server
            // sends keep-alive comments, and 90 s of silence means the connection is dead even though
            // the socket still looks open. Without a ceiling a half-open connection stays forever.
            readTimeout = 90_000
            setRequestProperty("Accept", "text/event-stream")
            setRequestProperty("Cache-Control", "no-cache")
            // The server authenticates the stream with the same session cookie the WebView holds.
            CookieManager.getInstance().getCookie("http://127.0.0.1:${Guest.PORT}/")
                ?.let { setRequestProperty("Cookie", it) }
        }
        conn = c
        val code = c.responseCode
        if (code != HttpURLConnection.HTTP_OK) {
            Guest.line("notif-stream: HTTP $code (cookie ${if (c.getRequestProperty("Cookie") != null) "sent" else "MISSING"})")
            c.disconnect()
            conn = null
            throw java.io.IOException("HTTP $code")
        }
        Guest.line("notif-stream: listening for embedder notifications")
        BufferedReader(InputStreamReader(c.inputStream, Charsets.UTF_8)).use { reader ->
            var eventName: String? = null
            val data = StringBuilder()
            while (running) {
                val line = reader.readLine() ?: break
                // A malformed or hostile frame must not grow the buffer without bound.
                if (line.length > MAX_FRAME) {
                    Guest.line("notif-stream: dropping oversized frame (${line.length} bytes)")
                    eventName = null
                    data.setLength(0)
                    continue
                }
                when {
                    line.isEmpty() -> {
                        // Blank line ends a frame.
                        if (eventName == "embedder-notify" && data.isNotEmpty()) {
                            deliver(context, data.toString())
                        }
                        eventName = null
                        data.setLength(0)
                    }
                    line.startsWith("event:") -> eventName = line.substring(6).trim()
                    line.startsWith("data:") -> {
                        if (data.isNotEmpty()) data.append('\n')
                        data.append(line.substring(5).trimStart())
                    }
                    // `: comment` keep-alives and `id:`/`retry:` lines need no handling.
                }
            }
        }
        c.disconnect()
        conn = null
    }

    private fun deliver(context: Context, json: String) {
        runCatching {
            val m = org.json.JSONObject(json)
            Notifications.show(
                context,
                m.optString("title", "Pi Pocket"),
                m.optString("body", ""),
                m.opt("tag")?.toString(),
                m.opt("urgency")?.toString(),
                m.optJSONObject("approval")?.toString(),
            )
            Guest.line("notif-stream: posted tag=${m.opt("tag")} title=${m.optString("title").take(60)}")
        }.onFailure { Guest.line("notif-stream: bad message: ${it.message}") }
    }
}
