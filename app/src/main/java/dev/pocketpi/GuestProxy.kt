package dev.pocketpi

import android.net.LocalSocket
import android.net.LocalSocketAddress
import java.io.File
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Bridges the app's loopback TCP to the guest's unix socket.
 *
 * The userland's network is not the app's: a server listening on `127.0.0.1` *inside* the guest is not
 * reachable from the WebView. A unix socket is a filesystem object in the shared workspace, so it
 * crosses that boundary; this proxy turns it into the `http://127.0.0.1:8787` the WebView needs.
 *
 * Raw byte piping, so keep-alive, chunked bodies and SSE all pass through untouched.
 */
class GuestProxy(private val socketPath: File, private val port: Int = Guest.PORT) {

    @Volatile private var server: ServerSocket? = null
    @Volatile var lastError: String? = null
        private set

    private val lifecycleLock = Any()
    @Volatile private var stopping = false

    fun start() {
      synchronized(lifecycleLock) {
        if (server != null) return
        stopping = false
        thread(name = "guest-proxy", isDaemon = true) {
            try {
                val ss = ServerSocket()
                ss.reuseAddress = true
                // Bind every address: the in-app WebView uses loopback, but Chrome is a different app
                // and cannot reach this process's 127.0.0.1. The server's own sign-in still gates access.
                ss.bind(java.net.InetSocketAddress(InetAddress.getByName("0.0.0.0"), port), 128)
                synchronized(lifecycleLock) {
                    if (stopping) {
                        runCatching { ss.close() }
                        return@thread
                    }
                    server = ss
                }
                while (!ss.isClosed) {
                    val client = runCatching { ss.accept() }.getOrNull() ?: break
                    thread(name = "guest-proxy-conn", isDaemon = true) { serve(client) }
                }
            } catch (e: Throwable) {
                lastError = "${e.javaClass.simpleName}: ${e.message}"
            }
        }
      }
    }

    fun stop() {
      synchronized(lifecycleLock) {
        stopping = true
        runCatching { server?.close() }
        server = null
      }
    }

    val isRunning: Boolean get() = server?.isClosed == false

    /** Blocks until the guest's socket accepts a connection, or [timeoutMs] passes. */
    fun awaitGuestSocket(timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (socketPath.exists() && canConnect()) return true
            Thread.sleep(250)
        }
        return false
    }

    private fun canConnect(): Boolean = runCatching {
        LocalSocket().use { s ->
            s.connect(LocalSocketAddress(socketPath.absolutePath, LocalSocketAddress.Namespace.FILESYSTEM))
            true
        }
    }.getOrDefault(false)

    private fun serve(client: Socket) {
        runCatching { client.tcpNoDelay = true }
        var local: LocalSocket? = null
        try {
            local = connectUpstream()
            if (local == null) {
                // The guest server is not accepting yet. Close politely (FIN, not RST) so the browser retries
                // cleanly instead of surfacing ERR_CONNECTION_RESET for every /api request.
                runCatching { client.shutdownOutput() }
                return
            }
            val upstream = local
            // When one direction ends, half-close the other so the peer sees EOF. Without this a
            // request that finishes uploading leaves the response side open until the client times out.
            val up = thread(name = "guest-proxy-up", isDaemon = true) {
                pipe(upstream.inputStream, client.getOutputStream()) {
                    runCatching { client.shutdownOutput() }
                }
            }
            pipe(client.getInputStream(), local.getOutputStream()) {
                runCatching { upstream.shutdownOutput() }
            }
            up.join(2_000)
        } catch (e: Throwable) {
            lastError = "${e.javaClass.simpleName}: ${e.message}"
            Guest.line("proxy: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            // Order matters: signal end-of-response, let the client finish, then close. Closing a socket with
            // unread client bytes queued sends a RST, which the WebView reports per request.
            runCatching { client.shutdownOutput() }
            runCatching { local?.close() }
            // Drain whatever the client already sent before closing: closing a socket with unread bytes
            // queued sends a RST, which is what the WebView reported as ERR_CONNECTION_RESET per request.
            drain(client)
            runCatching { client.close() }
        }
    }

    /** The guest socket, with a few short retries: the server may be mid-restart when requests arrive. */
    private fun connectUpstream(): LocalSocket? {
        repeat(4) { attempt ->
            val candidate = LocalSocket()
            val ok = runCatching {
                candidate.connect(LocalSocketAddress(socketPath.absolutePath, LocalSocketAddress.Namespace.FILESYSTEM))
                true
            }.getOrDefault(false)
            if (ok) return candidate
            runCatching { candidate.close() }
            Thread.sleep(25L * (attempt + 1))
        }
        return null
    }

    /** Eats pending client bytes briefly, so the close is a FIN rather than a reset. */
    private fun drain(client: Socket) {
        runCatching { client.soTimeout = 120 }   // Socket#setSoTimeout in Kotlin
        val buf = ByteArray(8 * 1024)
        val deadline = System.currentTimeMillis() + 400
        runCatching {
            while (System.currentTimeMillis() < deadline) {
                if (client.getInputStream().read(buf) < 0) break
            }
        }
    }

    private fun pipe(from: java.io.InputStream, to: java.io.OutputStream, onEof: () -> Unit = {}) {
        val buf = ByteArray(16 * 1024)
        try {
            while (true) {
                val n = from.read(buf)
                if (n < 0) break
                to.write(buf, 0, n)
                to.flush()
            }
        } catch (_: Throwable) {
            // Either side closing is normal: SSE streams and keep-alive connections end this way.
        } finally {
            runCatching { onEof() }
        }
    }

    companion object {
        /** LAN address Chrome can reach; loopback belongs to this app alone. */
        fun lanAddress(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .flatMap { it.inetAddresses.toList() }
                .filter { it is java.net.Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
                .mapNotNull { it.hostAddress }
                .filter { it.isNotBlank() }
                .let { addresses ->
                    addresses.firstOrNull { it.startsWith("192.168.") || it.startsWith("10.") }
                        ?: addresses.firstOrNull()
                }
        }.getOrNull()
    }
}
