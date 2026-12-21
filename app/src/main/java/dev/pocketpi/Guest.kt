package dev.pocketpi

import android.content.Context
import android.os.Build
import com.nlengine.Distro
import com.nlengine.LinuxEngine
import com.nlengine.LinuxSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** Owns runtime provisioning, server lifecycle and guest state for the app. */
object Guest {

    /** What the UI shows. */
    enum class Phase { Idle, Rootfs, Node, Pocket, Starting, Ready, Failed }

    data class State(
        val phase: Phase = Phase.Idle,
        val detail: String = "",
        val url: String? = null,
        val log: List<String> = emptyList(),
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    data class Operation(
        val fraction: Float,
        val label: String,
        val step: Int = 1,
        val total: Int = 5,
        val elapsedMs: Long = 0L,
    )
    private val _operation = MutableStateFlow<Operation?>(null)
    val operation: StateFlow<Operation?> = _operation
    private var operationStarted = 0L

    /** Publishes determinate progress for the operation currently owning the UI. */
    fun progress(fraction: Float, label: String, step: Int? = null, total: Int? = null) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (_operation.value == null) operationStarted = now
        val previous = _operation.value
        val next = fraction.coerceIn(previous?.fraction ?: 0f, 1f)
        _operation.value = Operation(
            next,
            label,
            step ?: previous?.step ?: 1,
            total ?: previous?.total ?: 5,
            now - operationStarted,
        )
    }

    fun clearOperation() {
        _operation.value = null
        operationStarted = 0L
    }

    data class BootStep(val index: Int, val total: Int, val label: String) {
        val fraction: Float get() = (index.toFloat() / total).coerceIn(0f, 1f)
    }
    private val _boot = MutableStateFlow(BootStep(0, 10, "Setting up the Linux userland"))
    val boot: StateFlow<BootStep> = _boot

    /** Publishes the step the boot is actually executing, never a time-based estimate. */
    fun bootStep(index: Int, label: String) {
        val step = BootStep(index.coerceIn(0, 10), 10, label)
        _boot.value = step
        if (maintenance || _operation.value != null) {
            val base = if (maintenance) 0.75f else 0f
            val span = if (maintenance) 0.24f else 1f
            progress(
                base + span * step.fraction,
                if (maintenance) "Restarting the server · $label" else label,
                step.index + 1,
                step.total,
            )
        }
    }

    /** Every log and report lives here, so nothing has to be hunted for in Download. */
    val LOG_DIR = "/storage/emulated/0/.pi-pocket"

    /** Pinned so the WebView origin (= IndexedDB session storage) survives restarts. */
    const val PORT = 8787

    /** The guest's unix socket for the server; the app proxies it to [PORT] (see GuestProxy). */
    private const val GUEST_SOCKET = "/home/.pi-pocket/pocket.sock"
    private var proxy: GuestProxy? = null
    private const val ROOTFS_ASSET = "rootfs/alpaquita.tar.xz"
    private const val NODE_VERSION = "v24.19.0"
    private const val POCKET_VERSION = "0.36.1"
    val pocketVersion: String get() = POCKET_VERSION

    private val mutex = Mutex()
    /** One backup or restore at a time; see [duringMaintenance]. */
    private val maintenanceLock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverJob: kotlinx.coroutines.Job? = null
    /** Bumped per start: a killed run's late completion must not fail the run that replaced it. */
    @Volatile private var serverGen = 0
    /**
     * Set while backup/restore deliberately has the server down. The WebView's self-healing watchdog
     * restarts an unreachable server after ~10 s; without this it would race a long tar (minutes for
     * ~200 MB) and re-provision the very directory being archived. See WebActivity's watchdog loop.
     */
    @Volatile var maintenance: Boolean = false
        private set
    /** Set by an explicit Exit so the WebView watchdog never revives a deliberately stopped server. */
    @Volatile var poweredOff: Boolean = false
        private set
    /** Incremented by Exit so work admitted before it cannot bring the server back. */
    @Volatile private var startEpoch = 0
    /** Last lines the server printed, for the failure report. */
    private val serverTail = ArrayDeque<String>()
    private var context: Context? = null
    private var engine: LinuxEngine? = null
    private var session: LinuxSession? = null
    private var shellPath = "/bin/sh"

    private val home: File
        get() = File(
            context?.filesDir ?: error("Guest.home read before a context was attached (call Guest.attachLog)"),
            "home",
        ).apply { mkdirs() }

    private fun guestHome() = "/home"

    fun line(text: String) {
        if (!debugLogging()) return
        val safe = redact(text)
        val s = _state.value
        _state.value = s.copy(log = (s.log + safe).takeLast(600))
        appendLog(safe)
    }

    /**
     * Removes credentials and private network details from anything written to or shared from the
     * log. The log is intended to be sent to a maintainer, so a sign-in token must never survive
     * in it, even when a URL or a server response line happens to carry one.
     */
    private val REDACT_QUERY = Regex("""(?i)([?&#](?:token|code|key|api_key|apikey|secret|password|authorization|session|sig)=)[^&\s"'<>]+""")
    private val REDACT_BEARER = Regex("""(?i)(Bearer\s+)[A-Za-z0-9._~+/=-]+""")
    private val REDACT_JSON = Regex("""(?i)("(?:token|accessToken|refreshToken|password|secret|authorization|apiKey|api_key|cookie|ownerToken)"\s*:\s*")[^"]*""")
    private val REDACT_IP4 = Regex("""\b(?:10|192\.168|172\.(?:1[6-9]|2\d|3[01]))(?:\.\d{1,3}){2}\b""")
    private val REDACT_IP6 = Regex("""\b(?:[0-9A-Fa-f]{1,4}:){3,7}[0-9A-Fa-f]{0,4}\b""")
    private val REDACT_EMAIL = Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""")

    fun redact(text: String): String {
        var out = text
        ownerToken()?.takeIf { it.length >= 4 }?.let { out = out.replace(it, "<redacted>") }
        out = REDACT_QUERY.replace(out) { "${it.groupValues[1]}<redacted>" }
        out = REDACT_BEARER.replace(out) { "${it.groupValues[1]}<redacted>" }
        out = REDACT_JSON.replace(out) { "${it.groupValues[1]}<redacted>" }
        out = REDACT_IP4.replace(out, "<private-ip>")
        out = REDACT_IP6.replace(out, "<private-ip>")
        out = REDACT_EMAIL.replace(out, "<email>")
        return out
    }

    /**
     * Cached mirror of the `debug_log` preference. [debugLogging] is called from every log line and
     * every telemetry tick, so reading SharedPreferences each time loaded the prefs XML on hot
     * paths. The value is refreshed on attach and whenever the drawer toggles the switch.
     */
    @Volatile private var debugFlag: Boolean = false

    /** Debug logging is opt-in from the drawer; the log file is untouched while it is off. */
    fun debugLogging(): Boolean = debugFlag

    fun setDebugLogging(ctx: android.content.Context, on: Boolean) {
        val app = ctx.applicationContext
        app.getSharedPreferences("pi-pocket", android.content.Context.MODE_PRIVATE)
            .edit().putBoolean("debug_log", on).apply()
        context = app
        debugFlag = on
        if (on) attachLog(app) else synchronized(logLock) { logFile = null }
    }

    @Volatile private var logFile: File? = null
    private val logLock = Any()

    /** Points the log at [LOG_DIR] when shared storage is writable, else at app storage. */
    fun attachLog(ctx: Context) {
        val app = ctx.applicationContext
        context = app
        // Hydrate the cached flag from disk once per process, before anything reads it.
        debugFlag = app.getSharedPreferences("pi-pocket", Context.MODE_PRIVATE)
            .getBoolean("debug_log", false)
        synchronized(logLock) {
            val target = resolveLogFile(app)
            if (logFile?.absolutePath != target.absolutePath) {
                logFile = target
                // whatever happened before the file existed must not be lost
                _state.value.log.forEach { appendLog(it) }
                appendLog("---- pi-pocket started ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())} · logging to ${target.absolutePath} ----")
            }
        }
    }

    /** The log file for the current setting, without creating it. App storage is the fallback. */
    private fun resolveLogFile(ctx: Context): File = runCatching {
        if (android.os.Environment.isExternalStorageManager()) {
            val external = File(LOG_DIR)
            if (debugLogging() && !external.isDirectory) external.mkdirs()
            if (external.isDirectory && external.canWrite()) File(external, "app.log") else null
        } else null
    }.getOrNull() ?: File(ctx.filesDir, "log/app.log")

    val logPath: String? get() = if (debugLogging()) logFile?.absolutePath else null

    private fun appendLog(text: String) {
        if (!debugLogging()) return
        synchronized(logLock) {
            val f = logFile ?: resolveLogFile(context ?: return).also { logFile = it }
            runCatching {
                if (f.exists() && f.length() > 1_000_000) {
                    val old = File(f.parentFile, "app.log.1")
                    old.delete()
                    f.renameTo(old)
                }
                f.parentFile?.mkdirs()
                f.appendText(text + "\n")
            }
        }
    }

    private fun phase(p: Phase, detail: String = "") {
        _state.value = _state.value.copy(phase = p, detail = detail)
        if (detail.isNotEmpty()) line(detail)
    }

    /** Opens (installing if needed) the one session. Cheap after the first call. */
    private suspend fun sessionLocked(ctx: Context): LinuxSession = withContext(Dispatchers.IO) {
        context = ctx.applicationContext
        session?.takeIf { it.isActive }?.let { return@withContext it }
        val eng = engine ?: LinuxEngine.install(ctx.applicationContext).also { engine = it }
        val dir = File(eng.rootfsDir, Distro.ALPAQUITA.dirName)
        if (!File(dir, ".nlengine_install").isFile) {
            phase(Phase.Rootfs, "unpacking the Linux userland (${ROOTFS_ASSET})")
            eng.installRootfs(Distro.ALPAQUITA, ROOTFS_ASSET)
        }
        val s = eng.session(Distro.ALPAQUITA)
        shellPath = if (File(s.rootfs, "bin/sh").exists()) "/bin/sh" else "/usr/bin/sh"
        bindWorkspace(eng, s)
        session = s
        s
    }

    /**
     * Binds the app's private workspace at [guestHome] and, when All-Files-Access is held, shared
     * storage at its real path.
     *
     * This MUST be used by every session, not just the one that runs the app's own commands. The
     * server runs in its own session ([startServer]); when that one skipped the storage bind, the
     * agent inside it could read /home but got `No such file or directory` for /storage/emulated/0,
     * which reads as "permissions are broken" while every Android permission is in fact granted.
     */
    private fun bindWorkspace(eng: LinuxEngine, s: LinuxSession) {
        s.bind(home.absolutePath, guestHome(), ro = false)
        bindCpuTopology(s)
        val manager = runCatching { android.os.Environment.isExternalStorageManager() }.getOrDefault(false)
        val shared = runCatching { eng.sharedStoragePath() }.getOrNull()
        when {
            !manager -> line("storage: All-Files-Access NOT granted - /storage/emulated/0 is not bound into the guest")
            shared == null -> line("storage: shared storage path unavailable - /storage/emulated/0 is not bound")
            else -> {
                s.bind(shared, shared, ro = false)
                line("storage: bound $shared into the guest (rw)")
            }
        }
    }

    private fun bindCpuTopology(s: LinuxSession) {
        val cores = runCatching {
            File("/proc/cpuinfo").readLines().count { it.startsWith("processor") }
        }.getOrDefault(0)
        if (cores <= 0) {
            line("cpu: /proc/cpuinfo has no processor lines - onnxruntime will run without CPU detection")
            return
        }
        val list = "0-" + (cores - 1)
        runCatching {
            val sys = File(s.rootfs, "sys/devices/system/cpu").apply { mkdirs() }
            for (name in listOf("possible", "present", "online")) {
                val f = File(sys, name)
                // Always rewrite: the core count can change if the device is re-read on a different
                // power profile, and these are four bytes.
                f.writeText(list + "\n")
            }
            // The guest's /sys is otherwise empty; a per-cpu topology/ listing keeps tools that
            // walk it (lscpu, some node addons) from failing on a missing directory.
            for (i in 0 until cores) {
                File(sys, "cpu$i/topology").mkdirs()
                File(sys, "cpu$i/topology/core_id").writeText("$i\n")
                File(sys, "cpu$i/topology/physical_package_id").writeText("0\n")
            }
            line("cpu: $cores cores exposed to the guest as /sys/devices/system/cpu/$list")
        }.onFailure { line("cpu: could not write the topology into the rootfs - ${it.message}") }
    }

    /** Runs a command in the guest and streams nothing; the output is the result. */
    suspend fun run(cmd: String, timeoutMs: Long = 30 * 60_000L): Triple<Int, String, Long> =
        withContext(Dispatchers.IO) {
            val s = mutex.withLock { sessionLocked(context!!) }
            val started = System.nanoTime()
            val r = kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
                s.exec(shellPath, listOf("-c", cmd))
            }
            val ms = (System.nanoTime() - started) / 1_000_000
            if (r == null) Triple(-1, "timed out after ${timeoutMs / 1000}s", ms) else Triple(r.exitCode, r.output, ms)
        }

    /** Runs a command, appending its output to the on-screen log. */
    suspend fun step(title: String, cmd: String, timeoutMs: Long = 30 * 60_000L): Boolean {
        phase(_state.value.phase, title)
        val (code, out, ms) = run(cmd, timeoutMs)
        val tail = out.trim().lines().filter { it.isNotBlank() }.takeLast(12).joinToString("\n")
        line("• $title — exit $code in ${ms / 1000}s" + if (tail.isEmpty()) "" else "\n$tail")
        return code == 0
    }

    /** What the app and its guest are: the About screen and the page's JSON handshake read this. */
    fun about(ctx: Context): Map<String, String> = runCatching {
        val pm = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) pm.longVersionCode else pm.versionCode.toLong()
        mapOf(
            "app" to (pm.versionName ?: "?"),
            "appCode" to code.toString(),
            "package" to ctx.packageName,
            "distro" to "Alpaquita glibc",
            "node" to NODE_VERSION,
            "piPocket" to POCKET_VERSION,
            "port" to PORT.toString(),
            "provisioned" to isProvisioned().toString(),
            "webview" to (android.webkit.WebView.getCurrentWebViewPackage()?.versionName ?: "?"),
            "android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "device" to "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
        )
    }.getOrElse { mapOf("app" to "?", "error" to (it.message ?: "unavailable")) }

    fun isProvisioned(): Boolean {
        val ctx = context ?: return false
        val h = File(ctx.filesDir, "home")
        return File(h, "pi-pocket/node_modules/pi-pocket/package.json").isFile &&
            File(h, "node/bin/node").isFile
    }

    /** What the server answers over real HTTP from the app's side. A blank WebView needs this to be known. */
    suspend fun httpCheck(path: String = "/"): String = withContext(Dispatchers.IO) { runCatching {
        val c = java.net.URL("http://127.0.0.1:$PORT$path").openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 4000
        c.readTimeout = 4000
        c.instanceFollowRedirects = false
        c.setRequestProperty("Accept", "text/html")
        val code = c.responseCode
        val len = c.getHeaderField("content-length") ?: runCatching {
            (c.inputStream ?: c.errorStream)?.use { it.readNBytes(4096).size.toString() } ?: "0"
        }.getOrDefault("?")
        val ct = c.getHeaderField("content-type") ?: "?"
        c.disconnect()
        "HTTP $code · $ct · $len bytes"
    }.getOrElse { "no HTTP answer: ${it.javaClass.simpleName}: ${it.message}" } }

    suspend fun serverRunning(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            java.net.Socket().use { s ->
                s.connect(java.net.InetSocketAddress("127.0.0.1", PORT), 1500)
            }
            true
        }.getOrDefault(false)
    }

    private fun ownerToken(): String? = runCatching {
        val cfg = File(home, ".pi-pocket/config.json")
        if (!cfg.isFile) return null
        val text = cfg.readText()
        Regex("\"ownerToken\"\\s*:\\s*\"([^\"]+)\"").find(text)?.groupValues?.get(1)
    }.getOrNull()

    fun url(): String = ownerToken()?.let { "http://127.0.0.1:$PORT/login?token=$it" }
        ?: "http://127.0.0.1:$PORT/"

    /**
     * One-time sign-in path for a separate browser. The owner token goes in the Authorization
     * header; Chrome receives only a single-use code that expires in a minute.
     */
    fun signInLinkPath(): String? {
        val token = ownerToken() ?: run { line("browser: no owner token for a sign-in link"); return null }
        return runCatching {
            val c = java.net.URL("http://127.0.0.1:$PORT/api/sign-in-link").openConnection() as java.net.HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = 5_000
            c.readTimeout = 5_000
            c.setRequestProperty("X-Pocket", "1")
            c.setRequestProperty("Authorization", "Bearer $token")
            val code = c.responseCode
            val body = c.inputStream.bufferedReader().use { it.readText() }
            c.disconnect()
            if (code != 200) {
                line("browser: sign-in-link HTTP $code")
                return null
            }
            Regex("\"path\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1)
        }.onFailure { line("browser: sign-in-link failed: ${it.message}") }.getOrNull()
    }

    suspend fun provisionAndStart(ctx: Context) {
        // A previous operation leaves its fraction at 1.0 and progress() only clamps upward, so every
        // new operation would otherwise start at 100%. Reset before publishing any new fraction.
        clearOperation()
        // Exit must stick: only an explicit start (provisionInBackground) clears poweredOff.
        // Backup/restore/update/restart call this directly on their exit paths; after Exit they must no-op.
        if (poweredOff) return
        try {
            bootStep(0, "Setting up the Linux userland")
            phase(Phase.Rootfs, "checking the Linux userland")
            mutex.withLock { sessionLocked(ctx) }
            bootStep(1, "Checking Node.js")
            phase(Phase.Node, "checking Node")
            if (!step("node", "test -x /home/node/bin/node && echo present || echo missing")) return fail("probe failed")
            val hasNode = run("test -x /home/node/bin/node && echo yes || echo no").second.contains("yes")
            if (!hasNode) {
                bootStep(2, "Downloading Node.js")
                val nodeUrl = "https://nodejs.org/dist/$NODE_VERSION/node-$NODE_VERSION-linux-arm64.tar.xz"
                val nodeArchive = File(home, "node.tar.xz")
                val nodeTotal = remoteContentLength(nodeUrl)
                progress(0.20f, "Downloading Node.js", 3, 10)
                val download = watchFile(nodeArchive, 0.20f, 0.10f, "Downloading Node.js", nodeTotal) {
                    run(
                        "rm -f /home/node.tar.xz && curl -fsSL -o /home/node.tar.xz $nodeUrl",
                        20 * 60_000L,
                    )
                }
                if (download.first != 0) return fail("could not download Node (network?)")
                bootStep(2, "Installing Node.js")
                progress(0.30f, "Installing Node.js", 3, 10)
                val nodeExpected = archiveContentSize("J", "/home/node.tar.xz")
                val unpacked = File(home, "node.new")
                val extracted = coroutineScope {
                    val watcher = launch {
                        while (isActive) {
                            val bytes = treeSize(unpacked)
                            val f = if (nodeExpected > 0) 0.30f + 0.08f * (bytes.toFloat() / nodeExpected.toFloat()).coerceAtMost(1f) else 0.30f
                            progress(f, "Installing Node.js · ${ megabytes(bytes) }", 3, 10)
                            delay(350)
                        }
                    }
                    try {
                        step(
                            "unpacking Node $NODE_VERSION",
                            "rm -rf /home/node.new && mkdir -p /home/node.new " +
                                "&& tar -xJf /home/node.tar.xz -C /home/node.new --strip-components=1 " +
                                "&& /home/node.new/bin/node -v",
                            20 * 60_000L,
                        )
                    } finally { watcher.cancelAndJoin() }
                }
                if (!extracted) return fail("could not install Node (archive?)")
                val activated = step(
                    "activating Node $NODE_VERSION",
                    "rm -f /home/node.tar.xz " +
                        "&& { if [ -e /home/node ]; then mv /home/node /home/node.old; fi; } " +
                        "&& mv /home/node.new /home/node && rm -rf /home/node.old && /home/node/bin/node -v",
                )
                if (!activated) return fail("could not activate Node")
                bootStep(3, "Node.js is ready")
                progress(0.40f, "Node.js is ready", 4, 10)
            }

            bootStep(3, "Checking Pi Pocket")
            phase(Phase.Starting, "checking the installed pi-pocket runtime")
            val hasPocket = run("test -f /home/pi-pocket/node_modules/pi-pocket/package.json && echo yes || echo no").second.contains("yes")
            val installedPocket = Regex("\"version\"\\s*:\\s*\"([^\"]+)\"")
                .find(run("cat /home/pi-pocket/node_modules/pi-pocket/package.json 2>/dev/null").second)
                ?.groupValues?.get(1)
            // A fresh install should get the current npm release, not the bundled fallback. When
            // npm is unreachable the pin keeps an offline boot possible.
            val latest = resolveLatestPocketVersion()
            line("runtime version: registry=${latest ?: "unavailable"} baseline=$POCKET_VERSION installed=${installedPocket ?: "none"}")
            val needsInstall = !hasPocket || (latest != null && installedPocket != null && isNewer(latest, installedPocket))
            if (needsInstall) {
                bootStep(4, "Stopping the server for install")
                phase(Phase.Starting, "stopping the server to install pi-pocket")
                stopServer()
                bootStep(5, "Installing Pi Pocket")
                val action = if (hasPocket) {
                    "updating pi-pocket $installedPocket to latest"
                } else {
                    "installing pi-pocket@latest"
                }
                val modules = File(home, "pi-pocket/node_modules")
                val npmBaseline = 220L * 1024 * 1024
                progress(0.55f, "Installing Pi Pocket", 6, 10)
                val ok = coroutineScope {
                    val watcher = launch {
                        while (isActive) {
                            val bytes = treeSize(modules)
                            val f = 0.55f + 0.12f * (bytes.toFloat() / npmBaseline.toFloat()).coerceAtMost(1f)
                            progress(f, "Installing Pi Pocket · ${ megabytes(bytes) }", 6, 10)
                            delay(350)
                        }
                    }
                    try {
                        step(
                            action,
                            "export PATH=/home/node/bin:\$PATH && mkdir -p /home/pi-pocket && cd /home/pi-pocket " +
                                "&& (test -f package.json || npm init -y >/dev/null) " +
                                "&& npm install --ignore-scripts --no-audit --no-fund pi-pocket@latest " +
                                "> /home/npm-install.log 2>&1; rc=\$?; tail -25 /home/npm-install.log; exit \$rc",
                            45 * 60_000L,
                        )
                    } finally { watcher.cancelAndJoin() }
                }
                bootStep(6, "Pi Pocket is installed")
                progress(0.70f, "Pi Pocket is installed", 7, 10)
                if (!ok) {
                    // A failed fresh install leaves nothing to run, so that is fatal. A failed update
                    // still has the previous version on disk: keep serving it rather than leaving the
                    // app down over a network hiccup. The web-override guard will stand down against
                    // the older package and say so in the log.
                    if (!hasPocket) return fail("npm install failed (see the log)")
                    line("pi-pocket update failed; continuing with $installedPocket")
                }
            }

            if (!startHttp(ctx)) return
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            fail(e.message ?: e.javaClass.simpleName)
        }
    }


    /** Brings the guest process, app proxy and HTTP readiness up as one path. */
    private suspend fun startHttp(ctx: Context): Boolean {
        if (poweredOff) return false
        val epoch = startEpoch
        fun aborted(): Boolean = epoch != startEpoch
        phase(Phase.Starting, "starting the pi-pocket server on 127.0.0.1:$PORT")
        // `setsid … &` is not enough: the engine reaps children when the exec that spawned them ends,
        // which is exactly the "page loads, then every request is connection refused" failure. The server
        // is therefore one long-lived guest process, its output streamed into this app's log.
        if (aborted()) return false
        bootStep(6, "Starting the Pi Pocket server")
        progress(0.70f, "Starting the Pi Pocket server", 7, 10)
        startServer()
        kotlinx.coroutines.delay(700)
        if (aborted()) return false

        // Wait for the guest's socket, then put the app-side proxy in front of it.
        phase(Phase.Starting, "waiting for pi-pocket's socket")
        val g = GuestProxy(File(home, ".pi-pocket/pocket.sock"))
        bootStep(7, "Waiting for Pi Pocket to open its socket")
        progress(0.78f, "Waiting for the guest socket", 8, 10)
        val up = withContext(Dispatchers.IO) { g.awaitGuestSocket(90_000) }
        if (aborted()) { g.stop(); return false }
        if (!up) {
            line("guest socket missing at $GUEST_SOCKET — tail of the log follows")
            line(run("tail -20 /home/pi-pocket-server.log").second.ifBlank { "(no server log)" })
            g.stop()
            fail("the server never opened its socket"); return false
        }
        line("guest socket is up: $GUEST_SOCKET")
        proxy?.stop()
        proxy = g.also { it.start() }
        // The proxy listens on the app's loopback; give it a moment, then check the real thing.
        bootStep(8, "Checking the connection")
        progress(0.88f, "Checking the connection", 9, 10)
        var ready = false
        for (i in 1..40) {
            if (aborted()) return false
            if (serverRunning()) {
                val check = httpCheck("/login?token=" + (ownerToken() ?: ""))
                line("http check (/login): $check")
                if (check.startsWith("HTTP 2") || check.startsWith("HTTP 3")) { ready = true; break }
            }
            if (i % 8 == 0) phase(Phase.Starting, "waiting for the app-side proxy (${i / 4}s)")
            kotlinx.coroutines.delay(500)
        }
        if (!ready) {
            line("proxy says: " + (proxy?.lastError ?: "no error reported"))
            line("tcp: ${if (serverRunning()) "accepting" else "refused"} · http: " + httpCheck("/"))
            fail("the proxy could not answer HTTP on 127.0.0.1:$PORT"); return false
        }
        // Hold the notification stream from the app process, not the page: Android freezes a
        // backgrounded WebView, so the page's own SSE connection stops and the server keeps
        // believing the person is present. See NotifStream. The sheet's switch can turn this off;
        // a start here must respect that, or an off switch would quietly come back on with the
        // next server restart.
        if (Notifications.userEnabled(ctx)) {
            NotifStream.start(ctx)
        } else {
            line("notif-stream: not starting — notifications are switched off in the app")
        }
        for (i in 1..40) {
            if (ownerToken() != null) break
            kotlinx.coroutines.delay(250)
        }
        if (aborted()) return false
        val url = url()
        line("http check (/): " + httpCheck("/"))
        bootStep(9, "Ready")
        progress(1f, "Ready")
        _state.value = _state.value.copy(phase = Phase.Ready, detail = "ready", url = url)
        line("ready: $url")
        return true
    }

    /**
     * Runs the server as a supervised guest process.
     *
     * The engine tears a process down when the exec call that started it returns, so a backgrounded
     * `nohup … &` dies immediately (the UI then loads and every API request is refused). Keeping the exec
     * open — and reading its stdout through the `onOutput` callback — keeps Node alive and streams the
     * server log live.
     */
    private fun startServer() {
        val eng = engine ?: return
        val root = File(eng.rootfsDir, Distro.ALPAQUITA.dirName)
        val s = eng.sessionAt(root) // a second session: the main one stays free for commands
        // The server hosts the agent, so this session needs the SAME binds as the command session:
        // the workspace at /home and, when granted, shared storage at its real path.
        bindWorkspace(eng, s)
        val gen = ++serverGen
        serverTail.clear()
        serverJob = scope.launch {
            applyWebOverrides()
            serverStartedAt = android.os.SystemClock.elapsedRealtime()
            line("server: starting node pi-pocket (run $gen)")
            val pkg = "/home/pi-pocket/node_modules/pi-pocket"
            // --socket, not --port: the guest's loopback is not the app's, but a unix
            // socket is a file in the shared workspace, so the app can reach it and proxy it to the WebView.
            // Node's compile cache keeps the parsed/stripped TypeScript from being rebuilt on every
            // boot - the server entry is a .ts file loaded through strip-types.js. One env var, on
            // disk under the app's own data dir, so it survives restarts and needs no npm change.
            val cmd = "export PATH=/home/node/bin:\$PATH NODE_COMPILE_CACHE=/home/.pi-pocket/node-cache && " +
                "cd $pkg && rm -f $GUEST_SOCKET && " +
                "exec node --import $pkg/bin/strip-types.js $pkg/src/server/main.ts " +
                "--socket $GUEST_SOCKET --data /home/.pi-pocket"
            val r = runCatching {
                s.exec(shellPath, listOf("-c", cmd)) { chunk ->
                    chunk.lines().filter { it.isNotBlank() }.forEach { text ->
                        synchronized(serverTail) {
                            serverTail.addLast(text.take(240))
                            while (serverTail.size > 40) serverTail.removeFirst()
                        }
                        line("server| ${text.take(240)}")
                    }
                }
            }
            // A newer start replaced this one (Restart, retry, re-entry): say nothing, it is already handled.
            if (gen != serverGen) return@launch
            val why = r.exceptionOrNull()?.let { "server stopped: ${it.message}" }
                ?: "server exited (code ${r.getOrNull()?.exitCode ?: "?"})"
            line(why)
            synchronized(serverTail) {
                if (serverTail.isNotEmpty()) line("-- last server lines --\n" + serverTail.takeLast(12).joinToString("\n"))
            }
            _state.value = _state.value.copy(phase = Phase.Failed, detail = why)
        }
    }

    /** Kills the server process and forgets its supervision. */
    suspend fun stopServer() {
        serverGen++ // anything still running belongs to an older generation
        val hadJob = serverJob != null
        serverJob?.cancel()
        serverJob = null
        // The stream holds a socket to the proxy; close it before the proxy goes away.
        NotifStream.stop()
        proxy?.stop()
        proxy = null
        // A warm boot has no live server and often no socket. Skip the guest execs entirely then:
        // each one spins a shell and a session lock, and the wait loop sleeps for nothing.
        val socket = File(home, ".pi-pocket/pocket.sock")
        if (hadJob || socket.exists()) {
            run("pkill -f 'pi-pocket/src/server/[m]ain.ts' 2>/dev/null; true")
            // Wait for the socket to really go, otherwise the next start finds a dead file and exits.
            for (i in 1..20) {
                if (!socket.exists()) break
                kotlinx.coroutines.delay(150)
            }
        } else {
            line("stop: no live server, nothing to stop")
        }
        _state.value = _state.value.copy(phase = Phase.Idle, url = null)
    }

    suspend fun restart(ctx: Context) {
        if (updateInFlight || maintenance || provisionInFlight) return
        stopServer()
        provisionAndStart(ctx)
    }

    /**
     * Power off from the drawer or the notification: stop the guest server, release the foreground
     * service and close the web window. Runs on the app scope because it outlives either activity.
     */
    fun powerOff(context: Context) {
        line("power: shutting down Pi Pocket")
        poweredOff = true
        startEpoch++
        clearOperation()
        _state.value = _state.value.copy(phase = Phase.Idle, url = null, detail = "Powered off")
        // Dismiss the shade before the guest shutdown; the latter can wait for a socket to close.
        GuestService.stop(context.applicationContext)
        scope.launch {
            stopServer()
            withContext(Dispatchers.Main.immediate) {
                WebActivity.closeLive()
                MainActivity.closeLive()
                runCatching {
                    (context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager)
                        .appTasks.forEach { it.finishAndRemoveTask() }
                }
            }
        }
    }

    /** When this server generation started, for the drawer's uptime line. 0 until the first start. */
    @Volatile var serverStartedAt: Long = 0L

    fun restartInBackground(ctx: Context, onDone: (String) -> Unit) {
        if (maintenance) { onDone("backup or restore in progress"); return }
        if (updateInFlight) { onDone("update in progress"); return }
        val epoch = startEpoch
        scope.launch {
            clearOperation()
            if (epoch != startEpoch) { onDone("cancelled by exit"); return@launch }
            val r = runCatching { restart(ctx) }.getOrElse { "restart failed: ${it.message}" }
            clearOperation()
            withContext(Dispatchers.Main) { onDone(if (r is String) r else "restarted") }
        }
    }

    /** Version actually installed in the guest, independent of the app's pinned default. */
    fun installedPocketVersion(): String = runCatching {
        val ctx = context ?: return "?"
        val pkg = java.io.File(java.io.File(ctx.filesDir, "home"),
            "pi-pocket/node_modules/pi-pocket/package.json")
        Regex("\"version\"\\s*:\\s*\"([^\"]+)\"")
            .find(pkg.readText())?.groupValues?.get(1) ?: "?"
    }.getOrDefault("?")

    /** True when [candidate] is a newer semantic version than [installed]. */
    fun isNewer(candidate: String, installed: String): Boolean {
        fun parts(v: String) = v.split('.').mapNotNull { it.toIntOrNull() }
        val a = parts(candidate); val b = parts(installed)
        if (a.size < 3 || b.size < 3) return false
        for (i in 0..2) if (a[i] != b[i]) return a[i] > b[i]
        return false
    }

    /** Latest published version from the npm registry, or null when offline. */
    private suspend fun resolveLatestPocketVersion(): String? = withContext(Dispatchers.IO) {
        run(
            "export PATH=/home/node/bin:\$PATH && npm view pi-pocket version 2>/dev/null | tail -1",
            30_000L,
        ).second.trim()
    }.takeIf { Regex("\\d+\\.\\d+\\.\\d+").matches(it) }

    /** Latest published version from the npm registry, or null when offline. */
    fun latestPocketVersion(onDone: (String?) -> Unit) {
        scope.launch {
            val found = resolveLatestPocketVersion()
            withContext(Dispatchers.Main) { onDone(found) }
        }
    }

    /** Installs a chosen pi-pocket version in place: server down, npm install, server back up.
     *  App data under /home/.pi-pocket is untouched. */
    fun updatePocketInBackground(ctx: Context, version: String, onDone: (String) -> Unit): Boolean {
        if (provisionInFlight || updateInFlight || !Regex("\\d+\\.\\d+\\.\\d+").matches(version)) return false
        val epoch = startEpoch
        provisionInFlight = true
        updateInFlight = true
        scope.launch {
            clearOperation()
            if (epoch != startEpoch) {
                provisionInFlight = false
                updateInFlight = false
                withContext(Dispatchers.Main) { onDone("cancelled by exit") }
                return@launch
            }
            try {
                phase(Phase.Starting, "updating pi-pocket to $version")
                stopServer()
                val ok = step(
                    "installing pi-pocket $version",
                    "export PATH=/home/node/bin:\$PATH && mkdir -p /home/pi-pocket && cd /home/pi-pocket " +
                        "&& (test -f package.json || npm init -y >/dev/null) " +
                        "&& npm install --ignore-scripts --no-audit --no-fund pi-pocket@$version " +
                        "> /tmp/npm-install.log 2>&1; rc=\$?; tail -25 /tmp/npm-install.log; exit \$rc",
                    45 * 60_000L,
                )
                if (ok) {
                    line("pi-pocket updated to $version")
                    startHttp(ctx)
                } else {
                    startHttp(ctx)
                    fail("pi-pocket update to $version failed; still running " + installedPocketVersion())
                }
            } finally {
                provisionInFlight = false
                updateInFlight = false
            }
            clearOperation()
            withContext(Dispatchers.Main) { onDone(_state.value.detail) }
        }
        return true
    }

    private fun fail(why: String) {
        _state.value = _state.value.copy(phase = Phase.Failed, detail = why)
        line("FAILED: $why")
    }

    /** Writes the support dump: always to app storage (shareable from there), plus Download when allowed. */
    suspend fun writeDiag(ctx: Context): java.io.File? = runCatching {
        val text = diagTail()
        val f = java.io.File(ctx.filesDir, "pi-pocket-diag.txt")
        f.writeText(text)
        runCatching {
            if (android.os.Environment.isExternalStorageManager()) {
                java.io.File(LOG_DIR).mkdirs()
                java.io.File(LOG_DIR, "diag.txt").writeText(text)
            }
        }
        f
    }.getOrNull()

    /** Diagnostics for the user (no adb): the log they need to hand over. */
    suspend fun diagTail(): String {
        val serverLog = runCatching { run("tail -60 /home/pi-pocket-server.log").second }.getOrDefault("")
        val node = runCatching {
            run("export PATH=/home/node/bin:\$PATH; node -v 2>&1; npm -v 2>&1; ls -l /home/.pi-pocket/pocket.sock 2>&1").second
        }.getOrDefault("")
        val dirs = runCatching { run("ls -la /home 2>&1 | head -20; echo ---; ls /home/pi-pocket/node_modules 2>&1 | head -20").second }.getOrDefault("")
        return redact(buildString {
            appendLine("== pi-pocket diag · " + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + " ==")
            appendLine("sdk: ${android.os.Build.VERSION.SDK_INT} · ${android.os.Build.MODEL}")
            context?.let { ctx -> appendLine("about: " + about(ctx).entries.joinToString(" · ") { "${it.key}=${it.value}" }) }
            appendLine("phase: ${_state.value.phase} — ${_state.value.detail}")
            appendLine("port: $PORT running=${serverRunning()}")
            appendLine("proxy: listening=${proxy?.isRunning} last=${proxy?.lastError ?: "-"}")
            appendLine("http /: " + httpCheck("/"))
            appendLine("provisioned: ${isProvisioned()}")
            appendLine("node/npm: ${node.trim().replace("\n", " / ")}")
            appendLine("-- /home --")
            appendLine(dirs.trim())
            appendLine("-- server log (tail 60) --")
            appendLine(serverLog.trim().ifBlank { "(empty)" })
            appendLine("-- app log (tail 60) --")
            appendLine(_state.value.log.takeLast(60).joinToString("\n"))
        })
    }
    /**
     * Where the app's disk actually went. An APK update never clears app data, so this list only ever grows
     * unless something removes a directory on purpose — see [cleanUp].
     */
    data class Usage(val rows: List<Pair<String, String>>, val total: String)

    data class CleanupResult(
        val freed: Long,
        val remaining: String,
        /** Steps that could not run to completion, by label. Empty when everything succeeded. */
        val failures: List<String> = emptyList(),
    )

    /** Bytes that [cleanUp] can actually reclaim: npm cache, temp files and the server log. */
    suspend fun cleanableBytes(): Long {
        val script = "for p in /home/.npm /tmp /var/tmp /home/pi-pocket-server.log; do " +
            "[ -e \"\$p\" ] && du -sb \"\$p\" 2>/dev/null | cut -f1; done"
        val out = runCatching { run(script).second }.getOrDefault("")
        return out.lineSequence().mapNotNull { it.trim().toLongOrNull() }.sum()
    }

    suspend fun usage(): Usage {
        val script = "for d in node pi-pocket/.npm-cache .pi-pocket .npm pi-pocket-server.log; do " +
            "p=/home/\$d; [ -e \"\$p\" ] || continue; " +
            "printf '%s\\t%s\\n' \"\$d\" \"\$(du -sh \"\$p\" 2>/dev/null | cut -f1)\"; done; " +
            "printf 'total\\t%s\\n' \"\$(du -sh /home 2>/dev/null | cut -f1)\""
        val out = runCatching { run(script).second }.getOrDefault("")
        val rows = out.lineSequence()
            .map { it.trim() }
            .filter { it.contains('\t') }
            .map { val (k, v) = it.split('\t', limit = 2); k to v }
            .toList()
        val total = rows.lastOrNull { it.first == "total" }?.second ?: "?"
        return Usage(rows.filter { it.first != "total" }, total)
    }

    // ------------------------------------------------------------------ backup / restore

    private fun backupTargets(): List<String> =
        listOf("node", "pi-pocket", ".pi-pocket", ".npmrc")

    /** Absolute path of the archive this build writes to. One file, timestamped, easy to hand over. */
    fun backupFile(ctx: Context): File =
        File(LOG_DIR, "pi-pocket-backup.tar.gz")

    /** True when a backup exists to restore. */
    fun backupExists(ctx: Context): Boolean = backupFile(ctx).isFile

    /** Stable identity of the current backup file, used to avoid re-restoring an applied backup. */
    fun backupKey(ctx: Context): String? {
        val f = backupFile(ctx)
        if (!f.isFile) return null
        return "${f.name}:${f.lastModified()}:${f.length()}"
    }

    /** Human summary of the existing backup, or null. */
    fun backupInfo(ctx: Context): String? {
        val f = backupFile(ctx)
        if (!f.isFile) return null
        val mb = f.length() / (1024.0 * 1024.0)
        val when_ = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(f.lastModified()))
        return String.format(java.util.Locale.US, "%.1f MB · %s", mb, when_)
    }

    /**
     * Writes a tar.gz of the guest's home to Download. The server is stopped first so the sqlite
     * database and its WAL are not captured mid-write — a hot copy of pocket.sqlite would restore
     * as a corrupt database.
     */
    /**
     * Runs [block] with the server intentionally down, without the WebView's watchdog (or anything
     * else) racing it back up. The flag is cleared however the block ends.
     */
    private suspend fun <T> duringMaintenance(block: suspend () -> T): T {
        // Serialise maintenance: two backups (or a backup and a restore) would both stop the server,
        // both tar or unpack into /home, and interleave their staged files and final moves. One at a
        // time, and the flag only clears when the last one is done.
        maintenanceLock.withLock {
            maintenance = true
            try {
                return block()
            } finally {
                maintenance = false
            }
        }
    }

    /**
     * Backup/restore outlive the drawer. The drawer's rememberCoroutineScope is tied to the sheet's
     * composition: closing it, or the page reloading, would cancel a multi-minute tar halfway and
     * leave no archive. These launch on the app-wide [scope] and report through [onDone].
     */
    /**
     * Provisioning on the app-wide scope, not the caller's.
     *
     * `provisionAndStart` takes tens of seconds (unpack, download Node, start the server). Launched
     * from a `LaunchedEffect` it is tied to the composition, so an activity recreation - Android
     * killing the app in the background is exactly that - cancels it halfway and the UI is left
     * describing a failure that never happened. This outlives the screen that asked for it, and a
     * second call is harmless: [provisionInFlight] makes it a no-op while one is running.
     */
    fun provisionInBackground(ctx: Context, onDone: (String) -> Unit = {}) {
        val onboardingDone = runCatching {
            ctx.getSharedPreferences("pi-pocket", Context.MODE_PRIVATE)
                .getBoolean("onboarding_done", false)
        }.getOrDefault(false)
        if (!onboardingDone) {
            line("Provision blocked: onboarding not complete")
            return
        }
        // An explicit Start/Retry/Restore is the only path that undoes an Exit.
        poweredOff = false
        if (provisionInFlight || updateInFlight || maintenance) return
        val epoch = startEpoch
        provisionInFlight = true
        scope.launch {
            clearOperation()
            if (epoch != startEpoch) { provisionInFlight = false; return@launch }
            try {
                provisionAndStart(ctx)
            } finally {
                provisionInFlight = false
            }
            withContext(Dispatchers.Main) { onDone(_state.value.detail) }
        }
    }

    /** True while [provisionInBackground] owns a boot; guards against two boots at once. */
    @Volatile private var provisionInFlight = false

    fun isProvisioning(): Boolean = provisionInFlight

    /** True while backup/restore has intentionally stopped the server. */
    fun isMaintaining(): Boolean = maintenance

    /** True while an in-app update owns the server; self-healing must stand down meanwhile. */
    @Volatile private var updateInFlight = false
    fun isUpdating(): Boolean = updateInFlight

    fun backupInBackground(ctx: Context, onDone: (String) -> Unit) {
        scope.launch {
            clearOperation()
            val r = runCatching { backup(ctx) }.getOrElse { "backup failed: ${it.message}" }
            withContext(Dispatchers.Main) {
                clearOperation()
                onDone(r)
            }
        }
    }

    fun restoreInBackground(ctx: Context, onDone: (String) -> Unit) {
        scope.launch {
            clearOperation()
            val r = runCatching { restore(ctx) }.getOrElse { "restore failed: ${it.message}" }
            withContext(Dispatchers.Main) {
                clearOperation()
                onDone(r)
            }
        }
    }

    suspend fun backup(ctx: Context): String {
        val out = backupFile(ctx)
        if (!android.os.Environment.isExternalStorageManager()) {
            return "All-Files-Access is off — cannot write to Download"
        }
        return duringMaintenance m@{
        phase(_state.value.phase, "stopping the server for a consistent backup")
        progress(0.05f, "Stopping the server", 1, 5)
        stopServer()
        out.parentFile?.mkdirs()
        // Only names that exist are passed: tar aborts a whole archive on one missing member.
        // `home` is the host directory behind the bind, so existence is checked here, in Kotlin.
        val targets = backupTargets().filter { File(home, it).exists() }.joinToString(" ")
        if (targets.isEmpty()) {
            provisionAndStart(ctx)
            return@m "nothing to back up yet"
        }
        // Archive inside the bind first, then move it to Download host-side: that keeps the tar
        // independent of whether shared storage is mounted in the guest at all.
        val staged = "/home/.backup.tar.gz"
        // `echo exit=$?` captures tar's status, but the LAST command is `ls`, so the shell's own exit
        // code is always 0. Read tar's status out of the output instead of trusting `code`.
        val stagedHost = File(home, ".backup.tar.gz")
        val sourceBytes = backupTargets().filter { File(home, it).exists() }.sumOf { treeSize(File(home, it)) }
        progress(0.15f, "Creating the archive", 2, 5)
        val cmd = "cd /home && rm -f $staged && tar czf $staged $targets 2>&1; echo exit=\$?; ls -l $staged 2>&1"
        val (code, text, _) = watchFile(stagedHost, 0.15f, 0.40f, "Creating the archive", sourceBytes) {
            run(cmd, 20 * 60_000L)
        }
        val tarRc = Regex("exit=(\\d+)").find(text)?.groupValues?.get(1)?.toIntOrNull()
        progress(0.55f, "Saving the archive", 3, 5)
        // Copy to a temp file beside the destination and rename only once it is complete, so a
        // failure (or a full disk) cannot destroy the previous good backup.
        val copied = if (tarRc != 0) false else {
            val tmpOut = File(out.parentFile, out.name + ".part")
            watchFile(tmpOut, 0.55f, 0.15f, "Saving the archive", stagedHost.length()) {
                runCatching {
                    stagedHost.copyTo(tmpOut, overwrite = true)
                    if (tmpOut.length() > 1024 && tmpOut.renameTo(out)) {
                        stagedHost.delete(); true
                    } else {
                        tmpOut.delete(); false
                    }
                }.getOrElse { line("backup: could not move the archive to Download: ${it.message}"); false }
            }
        }
        val ok = tarRc == 0 && copied && out.isFile && out.length() > 1024
        if (!ok) {
            line("backup FAILED (tar exit ${tarRc ?: "?"}, shell $code)\n$text")
            // The server is down either way; put it back so the app is usable.
            provisionAndStart(ctx)
            return@m "backup failed: ${text.trim().lines().lastOrNull() ?: "unknown"}"
        }
        progress(0.75f, "Restarting the server", 4, 5)
        val summary = backupInfo(ctx) ?: "${out.length()} bytes"
        line("backup written: ${out.absolutePath} ($summary)")
        // The archive carries .npmrc, which holds the provider API key, and the whole session
        // database. It is written unencrypted to shared storage so it can be copied off the phone.
        // Say so every time: whoever takes backups needs to know they are handling secrets.
        line("backup: NOTE - this archive contains credentials (.npmrc) and session data, unencrypted")
        provisionAndStart(ctx)
        progress(1f, "Backup complete", 5, 5)
        "backed up to ${out.name} ($summary)"
        }
    }

    /**
     * Unpacks the archive from Download over the guest's home, then reprovisions.
     *
     * Staging is `/home/.restore-tmp` — the *same* filesystem as the bind's contents, so the
     * final move is an atomic rename rather than a copy. The archive is fully unpacked and checked
     * before anything live is touched, and only the archived names are replaced, so an interrupted
     * restore cannot leave the guest half-empty.
     */
    suspend fun restore(ctx: Context): String {
        val src = backupFile(ctx)
        if (!src.isFile) return "no backup at ${src.absolutePath}"
        return duringMaintenance r@{
        phase(_state.value.phase, "stopping the server for restore")
        progress(0.05f, "Stopping the server", 1, 6)
        stopServer()

        val names = backupTargets().joinToString(" ")
        // Stage the archive inside the bind so the unpack does not depend on the storage bind.
        progress(0.12f, "Copying the backup", 2, 6)
        val stagedSrc = File(home, ".restore-src.tar.gz")
        val copied = watchFile(stagedSrc, 0.05f, 0.15f, "Copying the backup", src.length()) {
            runCatching { src.copyTo(stagedSrc, overwrite = true) }
        }
        if (copied.isFailure) {
            provisionAndStart(ctx)
            return@r "restore failed: could not read ${src.name}: ${copied.exceptionOrNull()?.message}"
        }
        progress(0.20f, "Unpacking the backup", 3, 6)
        val tmp = "/home/.restore-tmp"
        // Reject members that could escape the extraction root. Symlinks are kept: node_modules
        // legitimately contains them, and their targets are not paths tar will write through here.
        val listing = run("tar tzf /home/.restore-src.tar.gz 2>&1").second
        val unsafe = listing.lineSequence()
            .map { it.substringBefore(" -> ").substringBefore(" linked to ").trim() }
            .filter { it.startsWith("/") || it.split("/").contains("..") }
            .take(3)
            .toList()
        if (unsafe.isNotEmpty()) {
            run("rm -rf $tmp /home/.restore-src.tar.gz")
            provisionAndStart(ctx)
            return@r "restore failed: archive contains unsafe paths (${unsafe.firstOrNull()})"
        }
        val cmd = "rm -rf $tmp && mkdir -p $tmp && tar xzf /home/.restore-src.tar.gz -C $tmp 2>&1; " +
            "rc=\$?; rm -f /home/.restore-src.tar.gz; echo exit=\$rc; ls -a $tmp 2>&1 | head -20"
        val unpackedDir = File(home, ".restore-tmp")
        val restoreExpected = archiveContentSize("z", "/home/.restore-src.tar.gz")
        val (code, text, _) = coroutineScope {
            val watcher = launch {
                while (isActive) {
                    val bytes = treeSize(unpackedDir)
                    val f = if (restoreExpected > 0) 0.20f + 0.30f * (bytes.toFloat() / restoreExpected.toFloat()).coerceAtMost(1f) else 0.20f
                    progress(f, "Unpacking the backup · ${ megabytes(bytes) }", 3, 6)
                    delay(350)
                }
            }
            try { run(cmd, 20 * 60_000L) } finally { watcher.cancelAndJoin() }
        }
        val tarRc = Regex("exit=(\\d+)").find(text)?.groupValues?.get(1) ?: "?"
        progress(0.50f, "Checking the installation", 4, 6)
        val okUnpack = tarRc == "0" && text.lineSequence().any { it.trim() == "pi-pocket" }
        if (!okUnpack) {
            line("restore FAILED to unpack (exit $code)\n$text")
            run("rm -rf $tmp")
            provisionAndStart(ctx)
            return@r "restore failed: archive did not unpack"
        }
        // Swap without ever deleting the only copy of a live directory: rename each live target
        // aside first, move the replacement in, and only rm the old copy once every move succeeded.
        // Track exactly which targets were touched so rollback never rm -rf a live directory that
        // was skipped because it was missing from the archive, or whose backup move never ran.
        val backup1 = "/home/.restore-old"
        val swap = "rm -rf $backup1 && mkdir -p $backup1; : > $backup1/.moved; : > $backup1/.installed; ok=1; " +
            "for d in $names; do [ -e \"$tmp/\$d\" ] || continue; " +
            "if [ -e \"/home/\$d\" ]; then mv \"/home/\$d\" \"$backup1/\$d\" || { echo backup-failed:\$d; ok=0; break; }; " +
            "echo \"\$d\" >> $backup1/.moved; fi; " +
            "mv \"$tmp/\$d\" /home/ || { echo move-failed:\$d; ok=0; break; }; " +
            "echo \"\$d\" >> $backup1/.installed; done; " +
            "if [ \"\$ok\" = 1 ]; then rm -rf $backup1 $tmp; echo restored; " +
            "else echo rolling-back; for d in $names; do " +
            "if grep -qx \"\$d\" $backup1/.moved; then rm -rf \"/home/\$d\"; " +
            "mv \"$backup1/\$d\" /home/ || echo keep-backup:\$d; " +
            "elif grep -qx \"\$d\" $backup1/.installed; then rm -rf \"/home/\$d\"; " +
            "else echo untouched:\$d; fi; done; fi"
        progress(0.62f, "Replacing guest files", 5, 6)
        val swapStartBytes = treeSize(unpackedDir).coerceAtLeast(1L)
        val (scode, stext, _) = coroutineScope {
            val watcher = launch {
                while (isActive) {
                    val left = treeSize(unpackedDir)
                    val f = 0.62f + 0.16f * (1f - left.toFloat() / swapStartBytes.toFloat()).coerceIn(0f, 1f)
                    progress(f, "Replacing guest files · ${ megabytes(left) } left", 5, 6)
                    delay(350)
                }
            }
            try { run(swap, 10 * 60_000L) } finally { watcher.cancelAndJoin() }
        }
        if (scode != 0 || !stext.contains("restored") || stext.contains("move-failed") || stext.contains("backup-failed")) {
            line("restore: swap had trouble (exit $scode)\n$stext")
            provisionAndStart(ctx)
            return@r "restore partially applied — see the log"
        }
        line("restore: home replaced from ${src.name}; reprovisioning")
        progress(0.78f, "Restarting the server", 6, 6)
        provisionAndStart(ctx)
        progress(1f, "Restore complete", 6, 6)
        "restored from ${src.name}"
        }
    }

    private fun remoteContentLength(url: String): Long = runCatching {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = "HEAD"
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        val length = connection.contentLength.toLong()
        connection.disconnect()
        length
    }.getOrDefault(0L)

    private suspend fun archiveContentSize(flag: String, path: String): Long {
        // -v is required: tar's terse listing has no size column, so awk's $3 would be empty and
        // every total would be 0 — progress watchers then fall back to a constant fraction.
        val (_, out, _) = run("tar -tv$flag $path 2>/dev/null | awk '{sum += \$3} END {print int(sum)}'")
        return out.lineSequence().mapNotNull { it.trim().toLongOrNull() }.lastOrNull() ?: 0L
    }

    /** Runs [block] while publishing progress from the real bytes written to [file]. */
    private suspend fun <T> watchFile(
        file: File,
        base: Float,
        span: Float,
        label: String,
        total: Long,
        block: suspend () -> T,
    ): T = coroutineScope {
        val watcher = launch {
            while (isActive) {
                val bytes = file.length()
                val fraction = if (total > 0) base + span * (bytes.toFloat() / total.toFloat()).coerceAtMost(1f) else base
                progress(fraction, "$label · ${ megabytes(bytes) }")
                delay(350)
            }
        }
        try { block() } finally { watcher.cancelAndJoin() }
    }

    private fun treeSize(file: File): Long = runCatching {
        if (file.isFile) file.length()
        else file.walkTopDown().filter { it.isFile }.map { it.length() }.sum()
    }.getOrDefault(0L)

    private fun megabytes(bytes: Long): String =
        String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))

    private const val WEB_OVERRIDE_DIR = "web-override"

    private fun applyWebOverrides() {
        val listed = runCatching { context!!.assets.list(WEB_OVERRIDE_DIR) }.getOrNull()
        val names: List<String> = listed?.toList().orEmpty()
        if (names.isEmpty()) return
        val pkg = File(home, "pi-pocket/node_modules/pi-pocket")
        val manifest = runCatching { File(pkg, "package.json").readText() }.getOrElse {
            line("web override: skipped — no package.json at $pkg")
            return
        }
        val installed = Regex("\"version\"\\s*:\\s*\"([^\"]+)\"").find(manifest)?.groupValues?.get(1)
        // The bundled overrides are patch files for one exact release. Applying them to a different
        // version — especially a newer one — would overwrite shipped code with older code, so the
        // match has to be exact. Any other version is left alone and reported.
        if (installed != POCKET_VERSION) {
            line("web override: skipped — package is $installed, the bundled fixes target $POCKET_VERSION")
            return
        }
        val target = File(pkg, "web")
        for (name in names.sorted()) {
            runCatching {
                val out = File(target, name)
                context!!.assets.open("$WEB_OVERRIDE_DIR/$name").use { input ->
                    out.outputStream().use { input.copyTo(it) }
                }
                line("web override: $name (${out.length()} bytes)")
            }.onFailure { line("web override: $name failed: ${it.message}") }
        }
    }

    suspend fun cleanUp(): CleanupResult {
        clearOperation()
        val before = cleanableBytes()
        val npmCache = File(home, ".npm/_cacache")
        val npm = File(home, ".npm")
        // Each step reclaims independently: a failure in one must not discard what the others
        // already freed, so errors are recorded and the run continues.
        val failures = mutableListOf<String>()

        progress(0.10f, "Removing npm cache", 1, 4)
        val cacheStart = treeSize(npmCache).coerceAtLeast(1L)
        val cacheCode = runCatching {
            coroutineScope {
                val watcher = launch {
                    while (isActive) {
                        val left = treeSize(npmCache)
                        val f = 0.10f + 0.30f * (1f - left.toFloat() / cacheStart.toFloat()).coerceIn(0f, 1f)
                        progress(f, "Removing npm cache · ${ megabytes(left) } left", 1, 4)
                        delay(350)
                    }
                }
                try { run("rm -rf /home/.npm/_cacache 2>/dev/null; echo cleaned").first } finally { watcher.cancelAndJoin() }
            }
        }.onFailure {
            failures += "npm cache"
            line("cleanup: npm cache step failed — ${it.message}")
        }.getOrDefault(-1)

        progress(0.50f, "Clearing temporary files", 2, 4)
        val tmpCode = runCatching {
            run("rm -rf /tmp/* /var/tmp/* 2>/dev/null; echo cleaned").first
        }.onFailure {
            failures += "temporary files"
            line("cleanup: temporary files step failed — ${it.message}")
        }.getOrDefault(-1)

        progress(0.75f, "Removing old runtime copies", 3, 4)
        val npmStart = treeSize(npm).coerceAtLeast(1L)
        val npmCode = runCatching {
            coroutineScope {
                val watcher = launch {
                    while (isActive) {
                        val left = treeSize(npm)
                        val f = 0.75f + 0.15f * (1f - left.toFloat() / npmStart.toFloat()).coerceIn(0f, 1f)
                        progress(f, "Removing old runtime copies · ${ megabytes(left) } left", 3, 4)
                        delay(350)
                    }
                }
                try { run(": > /home/pi-pocket-server.log 2>/dev/null; rm -rf /home/.npm 2>/dev/null; echo cleaned").first } finally { watcher.cancelAndJoin() }
            }
        }.onFailure {
            failures += "old runtime copies"
            line("cleanup: runtime copies step failed — ${it.message}")
        }.getOrDefault(-1)

        progress(0.92f, "Checking remaining app data", 4, 4)
        val size = runCatching {
            val (_, out, _) = run("du -sh /home | cut -f1")
            out.lineSequence().map { it.trim() }.lastOrNull { it.matches(Regex("[0-9.]+[KMGT]")) }
        }.onFailure {
            failures += "size check"
            line("cleanup: size check failed — ${it.message}")
        }.getOrNull()

        val code = maxOf(cacheCode, tmpCode, npmCode)
        val after = cleanableBytes()
        val freed = (before - after).coerceAtLeast(0L)
        line("cleanup done (exit $code) — freed $freed bytes, /home is now ${size ?: "?"}")
        progress(1f, "Cleanup complete", 4, 4)
        return CleanupResult(freed, size ?: "", failures.toList())
    }
}

/** Remembers the last offered update and the version the user skipped. */
object UpdatePrefs {
    private const val PREFS = "pi-pocket-update"
    private fun prefs(ctx: android.content.Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)

    fun available(ctx: android.content.Context): String? =
        prefs(ctx).getString("available", null)
    fun setAvailable(ctx: android.content.Context, version: String?) {
        prefs(ctx).edit().putString("available", version).apply()
    }
    fun skipped(ctx: android.content.Context): String? =
        prefs(ctx).getString("skipped", null)
    fun setSkipped(ctx: android.content.Context, version: String?) {
        prefs(ctx).edit().putString("skipped", version).apply()
    }
}
