package dev.pocketpi

import android.annotation.SuppressLint
import android.content.Intent
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.collectAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.viewinterop.AndroidView
import dev.pocketpi.ui.Motion
import dev.pocketpi.ui.PocketBridge
import dev.pocketpi.ui.PocketTheme
import dev.pocketpi.ui.WebHost
import dev.pocketpi.ui.applySystemBarAppearance
import dev.pocketpi.ui.dumpLayout
import dev.pocketpi.ui.injectWebShims
import kotlinx.coroutines.channels.Channel

/** Hosts the WebView and the Material 3 drawer; system bars follow the page theme. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
class WebActivity : ComponentActivity(), WebHost {

    companion object {
        const val EXTRA_URL = "url"

        /** Notification answers (approvals) go into the page through the live activity, when there is one. */
        @Volatile private var live: java.lang.ref.WeakReference<WebActivity>? = null

        /** Power-off from the drawer or notification closes the web window, if there is one. */
        fun closeLive() {
            live?.get()?.finishAndRemoveTask()
            live = null
        }

        fun pushHostEvent(json: String) {
            val a = live?.get() ?: run { Guest.line("host event dropped (no live web window): $json"); return }
            a.runOnUiThread { dev.pocketpi.ui.pushHostEvent(a.web, json) }
        }

        /** Reload the live page with the current authenticated URL after a restore or update. */
        fun reloadAuthenticated() {
            val url = Guest.url()
            live?.get()?.let { activity -> activity.currentWeb()?.post { activity.currentWeb()?.loadUrl(url) } }
        }

        fun intent(from: ComponentActivity, url: String) =
            Intent(from, WebActivity::class.java).putExtra(EXTRA_URL, url)
    }

    private var web: WebView? = null
    private var bridge: PocketBridge? = null
    /** The browser handoff leaves Chrome on a different origin; recovery must not race first load. */
    private var pageLoaded = false
    /** WebView load progress, exposed for determinate reload progress in the drawer. */
    val webProgress = MutableStateFlow(0f)

    private var fileCallback: android.webkit.ValueCallback<Array<android.net.Uri>>? = null
    private var pendingWebRequest: android.webkit.PermissionRequest? = null
    /** Exactly what the page requested, so the post-dialog grant can match it. */
    private var pendingWebResources: Array<String>? = null

    /** Page colour changes arrive on the UI thread from the bridge. */
    private val themeChannel = Channel<dev.pocketpi.ui.PageTheme>(Channel.CONFLATED)

    private var captureFocus: android.media.AudioFocusRequest? = null

    /** Body of the last environment probe, so a second onPageFinished does not rewrite the file. */
    private var lastWebEnv: String? = null

    private val pickFile = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        fileCallback?.onReceiveValue(uris)
        fileCallback = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { darkUi() },
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { darkUi() },
        )
        super.onCreate(savedInstanceState)
        Guest.attachLog(this)
        val savedTheme = dev.pocketpi.ui.PageThemeStore.load(this)
        dev.pocketpi.ui.D.apply(savedTheme)
        applySystemBarAppearance(savedTheme.background, savedTheme.nav, savedTheme.isDark)
        live = java.lang.ref.WeakReference(this)
        if (dev.pocketpi.Guest.state.value.phase != dev.pocketpi.Guest.Phase.Ready) {
            Guest.line("web: restored without a runtime - handing off to the launcher card")
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            finish()
            return
        }
        // Long agent runs need the screen to stay awake when the person asks for it.
        val prefs = getSharedPreferences("pi-pocket", Context.MODE_PRIVATE)
        if (prefs.getBoolean("keep_screen_on", false)) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        // Permission prompts are user-initiated from onboarding or a web capture request; no Android
        // dialog may appear over the first frame, before the person has seen the app.
        // Report what the app believes it holds: enabled, POST grant, and each channel's importance.
        // Otherwise "notifications do nothing" and "notifications were never allowed" look identical
        // in the log.
        Notifications.reportState(this)
        val url = intent.getStringExtra(EXTRA_URL) ?: "http://127.0.0.1:${Guest.PORT}/"
        runCatching {
            val pkg = android.webkit.WebView.getCurrentWebViewPackage()
            Guest.line("webview: ${pkg?.packageName} ${pkg?.versionName}")
        }.onFailure { Guest.line("webview: provider unknown (${it.message})") }

        setContent {
            PocketTheme {
                val guestState by dev.pocketpi.Guest.state.collectAsState()
                val guestOperation by dev.pocketpi.Guest.operation.collectAsState()
                val serverReady = guestState.phase == dev.pocketpi.Guest.Phase.Ready

                // Seed from the last theme the page reported (persisted across boots), not from the
                // system night mode: a light page under a dark system setting otherwise composed the
                // whole drawer in the dark fallback palette first, and the drawer painted dark.
                val initial = remember {
                    dev.pocketpi.ui.PocketBridge.lastTheme
                        ?: dev.pocketpi.ui.PageThemeStore.load(this@WebActivity)
                }
                var pageTheme by remember { mutableStateOf(initial) }

                // Bridge → UI: the page reports its background whenever its theme changes.
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    for (theme in themeChannel) pageTheme = theme
                }
                // Until the page reports its colour, the strip is the palette background, which the
                // page replaces the moment its first theme token arrives.
                val targetBar = pageTheme.background?.let { Color(it) } ?: dev.pocketpi.ui.D.bg
                // Fade, don't pop: a hard colour switch mid-sheet-animation reads as a glitch.
                val bar by androidx.compose.animation.animateColorAsState(
                    targetBar,
                    androidx.compose.animation.core.tween(90),
                    label = "bar",
                )
                val onBar = if (bar.luminance() > 0.18f) Color.Black else Color.White

                val drawerState = androidx.compose.material3.rememberDrawerState(
                    androidx.compose.material3.DrawerValue.Closed
                )
                var drawerOpen by remember { mutableStateOf(false) }
                androidx.compose.runtime.LaunchedEffect(drawerOpen) {
                    if (drawerOpen) {
                        dev.pocketpi.Guest.line("drawer: opening")
                        drawerState.open()
                    } else drawerState.close()
                }
                androidx.compose.runtime.LaunchedEffect(drawerState) {
                    androidx.compose.runtime.snapshotFlow { drawerState.isOpen }.collect { open ->
                        if (!open && drawerOpen) drawerOpen = false
                    }
                }

                androidx.compose.runtime.LaunchedEffect(pageTheme) {
                    dev.pocketpi.ui.D.apply(pageTheme)
                }

                // Icons over the page colour: dark icons on a light page, light icons on a dark one.
                androidx.compose.runtime.LaunchedEffect(pageTheme) {
                    applySystemBarAppearance(pageTheme.background, pageTheme.nav, pageTheme.isDark)
                }

                val restartPrefs = androidx.compose.ui.platform.LocalContext.current
                    .getSharedPreferences("pi-pocket", android.content.Context.MODE_PRIVATE)
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    val prefs = restartPrefs
                    var misses = 0
                    while (true) {
                        kotlinx.coroutines.delay(5000)
                        if (Guest.isUpdating() || Guest.maintenance || Guest.poweredOff) {
                            misses = 0
                            continue
                        }
                        val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching {
                                java.net.Socket().use { s ->
                                    s.connect(java.net.InetSocketAddress("127.0.0.1", Guest.PORT), 1200); true
                                }
                            }.getOrDefault(false)
                        }
                        if (dev.pocketpi.Guest.isMaintaining()) {
                            misses = 0
                            continue
                        }
                        if (!ok && !prefs.getBoolean("auto_restart", true)) {
                            misses = 0
                            continue
                        }
                        misses = if (ok) 0 else misses + 1
                        if (misses >= 2) {
                            misses = 0
                            Guest.line("server unreachable — restarting it")
                            Guest.restartInBackground(this@WebActivity) {
                                currentWeb()?.post { currentWeb()?.reload() }
                            }
                        }
                    }
                }

                if (!serverReady) {
                    dev.pocketpi.ui.UnifiedProgress(
                        modifier = Modifier.fillMaxSize(),
                        stage = if (guestState.phase == dev.pocketpi.Guest.Phase.Failed) {
                            "starting the runtime"
                        } else {
                            guestOperation?.label ?: guestState.detail.ifBlank { "starting the server" }
                        },
                        fraction = guestOperation?.fraction ?: 0f,
                        step = guestOperation?.step ?: 1,
                        total = guestOperation?.total ?: 5,
                        elapsedMs = guestOperation?.elapsedMs ?: 0L,
                        failure = if (guestState.phase == dev.pocketpi.Guest.Phase.Failed) {
                            "The server did not start."
                        } else null,
                        onRetry = { dev.pocketpi.Guest.provisionInBackground(this@WebActivity) },
                        onLogs = { dev.pocketpi.ui.shareLogFile(this@WebActivity) },
                    )
                    return@PocketTheme
                }

                androidx.compose.material3.ModalNavigationDrawer(
                    drawerState = drawerState,
                    // Gestures are enabled only while the drawer is OPEN. A closed drawer must not
                    // steal horizontal swipes - that space belongs to the web page (tabs, carousels,
                    // horizontal scroll). But M3 gates its scrim tap-to-dismiss on this same flag:
                    // with `false` the scrim swallowed the tap and clicking outside did nothing.
                    // Open, the page is behind the scrim anyway, so drag-to-close costs nothing.
                    gesturesEnabled = drawerOpen,
                    scrimColor = dev.pocketpi.ui.D.scrim,
                    drawerContent = {
                        dev.pocketpi.ui.TelemetryDrawer(this@WebActivity, { drawerOpen = false }, drawerOpen)
                    },
                ) {
                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.compose.ui.platform.LocalLayoutDirection provides
                            androidx.compose.ui.unit.LayoutDirection.Ltr
                    ) {
                        val navBar by androidx.compose.animation.animateColorAsState(
                            pageTheme.nav?.let { Color(it) } ?: targetBar,
                            Motion.expressive(),
                            label = "navBar",
                        )
                        // The navigation bar's own inset in px: the strip the page colour must reach into.
                        val navInset = WindowInsets.navigationBars.getBottom(LocalDensity.current)
                        Box(
                            Modifier
                                .fillMaxSize()
                                // The page's own colour paints under both system bars: the flat, blended
                                // look Chrome gives, with no toolbar of ours in between. The top strip is
                                // the page surface; the bottom strip is drawn directly over the background
                                // here - a child with navigationBarsPadding() paints nothing behind the
                                // system nav bar, which is exactly the seam this replaces.
                                .background(bar)
                                .drawBehind {
                                    if (navInset > 0) {
                                        drawRect(
                                            color = navBar,
                                            topLeft = Offset(0f, size.height - navInset),
                                            size = Size(size.width, navInset.toFloat()),
                                        )
                                    }
                                }
                        ) {
                            Column(
                                Modifier
                                    .fillMaxSize()
                                    // The page area starts below the status bar and above the navigation
                                    // bar; the bars themselves show the page colour, not a hole.
                                    .statusBarsPadding()
                                    .navigationBarsPadding()
                                    .imePadding()
                            ) {
                                WebContent(url, Modifier.fillMaxSize()) { web = it }
                            }
                            // The left-edge strip: swiping in from the edge opens the drawer. M3's own
                            // gesture zone claims every drag near the edge, vertical scrolls included,
                            // so the drawer cannot rely on it. This strip is 14 dp and only reacts once
                            // the finger's intent is clearly horizontal (dx past 24 px and twice the
                            // vertical travel); anything vertical is left alone. The rail's leftmost
                            // button sits below it, so the strip stops 100 dp above the bottom.
                            Box(
                                Modifier
                                    .align(Alignment.CenterStart)
                                    .fillMaxHeight()
                                    .padding(bottom = 100.dp)
                                    .width(14.dp)
                                    .pointerInput(Unit) {
                                        awaitEachGesture {
                                            awaitFirstDown()
                                            var dx = 0f
                                            var dy = 0f
                                            var opened = false
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                val c = event.changes.firstOrNull() ?: break
                                                dx += c.positionChange().x
                                                dy += c.positionChange().y
                                                if (!opened && dx > 24f && dx > dy * 2f) {
                                                    opened = true
                                                    dev.pocketpi.Guest.line("drawer: edge swipe")
                                                    drawerOpen = true
                                                }
                                                if (opened) c.consume()
                                                if (!c.pressed) break
                                            }
                                        }
                                    }
                            )
                            dev.pocketpi.ui.EdgeTabHandle(
                                drawerOpen = drawerOpen,
                                onOpen = { drawerOpen = true },
                                modifier = Modifier.align(Alignment.CenterStart),
                            )
                        }
                    }
                }

                BackHandler(enabled = true) {
                    when {
                        drawerState.isOpen -> drawerOpen = false
                        web?.canGoBack() == true -> web?.goBack()
                        else -> finish()
                    }
                }
            }
        }
    }

    /** The drawer and the report actions read the live page through this. */
    /** The system night mode, outside Composition. */
    private fun darkUi(): Boolean =
        (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    fun currentWeb(): WebView? = web

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        currentWeb()?.post { currentWeb()?.reload() }
    }

    override fun onPageTheme(theme: dev.pocketpi.ui.PageTheme) {
        // Applied HERE, on the UI thread, before anything composes from it. Routing it only through
        // a LaunchedEffect leaves a window where the drawer composes from the stale (dark fallback)
        // palette, and that wrong palette persists for the whole drawer.
        if (dev.pocketpi.ui.D.apply(theme)) {
            dev.pocketpi.GuestService.themeChanged(this)
            dev.pocketpi.Notifications.refreshTheme(this)
        }
        themeChannel.trySend(theme)
    }

    /**
     * The page installed its host-event listener, so the events held back since load can go now.
     * Visibility is pushed again here because a page that subscribes after onResume missed the
     * first one.
     */
    override fun onHostListenerRegistered(id: String) {
        Guest.line("web: host listener registered ($id)")
        pushHostEvent("""{"type":"visibility"}""")
    }

    private fun isSystemDark(): Boolean =
        (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    override fun onDestroy() {
        // Release the capture focus even if the page never stopped the stream, or the mic stays
        // booked by this app and the next getUserMedia (or another app) cannot open it.
        abandonCaptureAudioFocus()
        web?.destroy()
        web = null
        if (live?.get() === this) live = null
        super.onDestroy()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    private fun WebContent(url: String, modifier: Modifier, onWeb: (WebView) -> Unit) {
        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        mediaPlaybackRequiresUserGesture = false
                        allowFileAccess = false
                        allowContentAccess = false
                        useWideViewPort = false
                        loadWithOverviewMode = false
                        setSupportZoom(false)
                        builtInZoomControls = false
                        displayZoomControls = false
                        textZoom = 100
                    }
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                            val host = r.url.host
                            if (host == "127.0.0.1" || host == "localhost") return false
                            runCatching {
                                startActivity(
                                    android.content.Intent(android.content.Intent.ACTION_VIEW, r.url)
                                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                            return true
                        }

                        override fun onPageStarted(v: WebView, url: String, favicon: android.graphics.Bitmap?) {
                            super.onPageStarted(v, url, favicon)
                            bridge?.noteNavigation(url)
                        }

                        override fun onPageFinished(v: WebView, url: String) {
                            pageLoaded = true
                            bridge?.noteNavigation(url)
                            Guest.line("web: loaded $url")
                            injectWebShims(v)
                            v.postDelayed({
                                // The environment probe is a diagnostic: with Debug logging off it
                                // must not write anything to .pi-pocket or app storage.
                                if (Guest.debugLogging()) {
                                    dev.pocketpi.ui.probeEnvironment(v) { report ->
                                        // The page finishes more than once per boot (login redirect). Only the
                                        // FIRST probe describes the environment; the rest are byte-identical
                                        // and only rewrite the same ~2 KB file with a new timestamp.
                                        if (report == lastWebEnv) {
                                            Guest.line("webenv: unchanged")
                                        } else {
                                            lastWebEnv = report
                                            dev.pocketpi.ui.writeReport(this@WebActivity, "pi-pocket-webenv.txt", report)
                                            Guest.line("webenv probed → ${Guest.LOG_DIR}/pi-pocket-webenv.txt")
                                        }
                                    }
                                }
                            }, 3000)
                            for (delay in longArrayOf(250, 1500)) {
                                v.postDelayed({
                                    v.evaluateJavascript(
                                        "window.dispatchEvent(new Event('resize'));" +
                                            "window.visualViewport&&window.visualViewport.dispatchEvent(new Event('resize'));",
                                        null,
                                    )
                                }, delay)
                            }
                        }

                        override fun shouldInterceptRequest(
                            v: WebView,
                            r: WebResourceRequest,
                        ): android.webkit.WebResourceResponse? {
                            val host = r.url.host ?: return null
                            if (host != "127.0.0.1" && host != "localhost") return null
                            val path = r.url.path ?: return null
                            if (!path.endsWith(".css")) return null
                            return runCatching {
                                val w = if (v.width > 0) v.width else resources.displayMetrics.widthPixels
                                val h = if (v.height > 0) v.height else resources.displayMetrics.heightPixels
                                val conn = java.net.URL(r.url.toString()).openConnection() as java.net.HttpURLConnection
                                conn.connectTimeout = 5_000
                                conn.readTimeout = 5_000
                                conn.setRequestProperty("Accept", "text/css")
                                // The server gates everything behind its auth cookie; without it this
                                // request gets the login page back and would be served as CSS.
                                android.webkit.CookieManager.getInstance()
                                    .getCookie(r.url.toString())?.let { conn.setRequestProperty("Cookie", it) }
                                val status = conn.responseCode
                                val type = conn.contentType.orEmpty()
                                if (status !in 200..299 || !type.contains("text/css")) {
                                    conn.disconnect()
                                    Guest.line("css: skipped $path ($status ${type.ifBlank { "no type" }})")
                                    return null
                                }
                                val css = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                                conn.disconnect()
                                val out = rewriteUnits(css, w, h, resources.displayMetrics.density)
                                if (out != css) Guest.line("css units→px: $path")
                                android.webkit.WebResourceResponse(
                                    "text/css", "utf-8", 200, "OK",
                                    mapOf("Cache-Control" to "no-store"),
                                    out.byteInputStream(Charsets.UTF_8),
                                )
                            }.getOrNull()
                        }

                        override fun onReceivedError(v: WebView, r: WebResourceRequest, e: android.webkit.WebResourceError) {
                            Guest.line("web: ERROR ${r.url} — ${e.errorCode} ${e.description}")
                        }

                        override fun onReceivedHttpError(v: WebView, r: WebResourceRequest, e: android.webkit.WebResourceResponse) {
                            Guest.line("web: HTTP ${e.statusCode} for ${r.url}")
                        }
                    }
                    // Downloads are fetched HERE, not by DownloadManager. DownloadManager runs in its own
                    // process: it has none of this WebView's cookies and no owner token, so every request
                    // it makes comes back 401/redirect-to-login. It is also handed relative URLs like
                    // "download?path=..." that it cannot resolve. So: resolve against the page URL,
                    // fetch on this side with the WebView's own cookies, and write through MediaStore.
                    setDownloadListener { rawUrl, userAgent, contentDisposition, mimeType, _ ->
                        val page = this.url
                        val abs = runCatching {
                            java.net.URI(page).resolve(rawUrl).toString()
                        }.getOrElse { rawUrl }
                        Guest.line("download: asked=${rawUrl.take(120)} → $abs")
                        downloadInApp(this@WebActivity, abs, userAgent, contentDisposition, mimeType)
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            webProgress.value = (newProgress.coerceIn(0, 100) / 100f)
                        }

                        override fun onPermissionRequest(request: android.webkit.PermissionRequest) {
                            val mic = request.resources.contains(android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                            val cam = request.resources.contains(android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE)
                            val need = buildList {
                                if (mic) add(android.Manifest.permission.RECORD_AUDIO)
                                if (cam) add(android.Manifest.permission.CAMERA)
                            }
                            val missing = need.filter {
                                checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED
                            }
                            // Grant EXACTLY what was asked for, nothing more: a grant that exceeds the
                            // request (video granted for an audio-only ask) can be treated as invalid by
                            // Chromium. SpeechRecognition asks for audio only, so the always-both grant
                            // makes dictation fail while getUserMedia succeeds.
                            val grantResources = request.resources.filter {
                                it == android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE ||
                                    it == android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE
                            }.toTypedArray()
                            if (grantResources.isEmpty()) {
                                request.deny()
                                Guest.line("web: capture DENIED - no supported resource requested")
                                return
                            }
                            Guest.line(
                                "web: permission ask origin=" + request.origin.toString() +
                                    " resources=" + grantResources.joinToString(",")
                            )
                            if (missing.isEmpty()) {
                                if (mic) requestCaptureAudioFocus()
                                request.grant(grantResources)
                                rememberGrantedOrigin(this@WebActivity, request.origin.toString())
                                Guest.line("web: granted " + grantResources.joinToString(","))
                            } else {
                                pendingWebRequest = request
                                pendingWebResources = grantResources
                                requestPermissions(missing.toTypedArray(), 2)
                            }
                        }

                        override fun onGeolocationPermissionsShowPrompt(
                            origin: String,
                            callback: android.webkit.GeolocationPermissions.Callback,
                        ) = callback.invoke(origin, true, false)

                        override fun onShowFileChooser(
                            view: WebView,
                            callback: android.webkit.ValueCallback<Array<android.net.Uri>>,
                            params: FileChooserParams,
                        ): Boolean {
                            fileCallback?.onReceiveValue(null)
                            fileCallback = callback
                            return runCatching { pickFile.launch(params.createIntent()); true }.getOrDefault(false)
                        }

                        override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                            Guest.line("console: ${m.message().take(300)}")
                            return true
                        }
                    }
                    androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(this) { _, _ ->
                        androidx.core.view.WindowInsetsCompat.CONSUMED
                    }
                    val b = PocketBridge(this@WebActivity)
                    bridge = b
                    addJavascriptInterface(b, "PiNative")
                    // Inject the shims before any page script runs: host.js reads window.pocketHost
                    // once at module load, so an onPageFinished shim arrives too late and the
                    // embedder bridge (notifications) never exists for the page.
                    runCatching {
                        androidx.webkit.WebViewCompat.addDocumentStartJavaScript(
                            this,
                            dev.pocketpi.ui.documentStartShims(),
                            setOf("http://127.0.0.1:" + Guest.PORT, "http://localhost:" + Guest.PORT),
                        )
                    }.onFailure { Guest.line("document-start inject failed: " + it.message) }
                    onWeb(this)
                    viewTreeObserver.addOnGlobalLayoutListener(object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
                        override fun onGlobalLayout() {
                            viewTreeObserver.removeOnGlobalLayoutListener(this)
                            if (width > 0 && height > 0) {
                                loadUrl(url)
                                Guest.line("web: loading after layout ${width}x${height}")
                            }
                        }
                    })
                }
            },
            update = { onWeb(it) },
        )
    }

    override fun onResume() {
        super.onResume()
        // The server holds notifications back while it believes the person is looking; tell it the
        // truth through the page's visibility() and a visibility event on both edges.
        PocketBridge.foreground = true
        pushHostEvent("""{"type":"visibility"}""")
        web?.postDelayed({
            val v = web ?: return@postDelayed
            val phase = dev.pocketpi.Guest.state.value.phase
            if (phase != dev.pocketpi.Guest.Phase.Ready && phase != dev.pocketpi.Guest.Phase.Starting) {
                Guest.line("web: runtime is $phase on resume — returning to the launcher")
                startActivity(Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                finish()
                return@postDelayed
            }
            val current = v.url.orEmpty()
            if (pageLoaded && phase == dev.pocketpi.Guest.Phase.Ready &&
                (current.isBlank() || current == "about:blank" || current.contains("/login"))
            ) {
                Guest.line("web: recovering in-app page after browser handoff")
                v.loadUrl(dev.pocketpi.Guest.url())
            }
        }, 600)
    }

    override fun onPause() {
        // The page must be told while its JavaScript still runs.
        //
        // super.onPause() suspends the WebView's JavaScript. Calling evaluateJavascript after it is
        // a silent no-op, so the page never runs its visibility handler, never POSTs
        // `visible=false`, and the server's app.watching() keeps returning true — which makes
        // Alerts.#wantsPush skip BOTH the embedder message and web push, so nothing is ever sent.
        //
        // foreground=false is therefore set before the event, so pageVisible() already answers
        // false through PiNative.visible(), whatever document.visibilityState still says at this
        // instant.
        PocketBridge.foreground = false
        pushHostEvent("""{"type":"visibility"}""")
        super.onPause()
    }

    private fun requestCaptureAudioFocus() {
        runCatching {
            val am = getSystemService(android.content.Context.AUDIO_SERVICE)
                as android.media.AudioManager
            // Release the previous request first: each getUserMedia grant builds a new
            // AudioFocusRequest, and abandoning only the last one would leave abandoned requests
            // piled up against the audio system.
            captureFocus?.let { runCatching { am.abandonAudioFocusRequest(it) } }
            val attrs = android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = android.media.AudioFocusRequest.Builder(
                android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
            )
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener { change ->
                    Guest.line("audioFocus: change=$change")
                }
                .build()
            captureFocus = req
            val result = am.requestAudioFocus(req)
            Guest.line(
                "audioFocus: requestAudioFocus=" + result +
                    (if (result == android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED) " (granted)" else " (NOT granted)")
            )
        }.onFailure { Guest.line("audioFocus: request failed: " + it.message) }
    }

    private fun abandonCaptureAudioFocus() {
        runCatching {
            val am = getSystemService(android.content.Context.AUDIO_SERVICE)
                as android.media.AudioManager
            captureFocus?.let { am.abandonAudioFocusRequest(it) }
            captureFocus = null
        }
    }

    /**
     * WebView keeps grant decisions per renderer process; Android keeps them per app. Record the
     * person's answer here so a renderer restart (recents swipe, activity recreated) can re-grant
     * the origin from its own memory instead of losing the microphone.
     */
    private fun rememberGrantedOrigin(context: android.content.Context, origin: String) {
        runCatching {
            val prefs = context.getSharedPreferences("pi-pocket", android.content.Context.MODE_PRIVATE)
            val set = prefs.getStringSet("granted_origins", emptySet())!!.toMutableSet()
            if (set.add(origin)) prefs.edit().putStringSet("granted_origins", set).apply()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 3) {
            val granted = grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
            Guest.line("permissions: POST_NOTIFICATIONS " + if (granted) "granted" else "DENIED - notifications stay silent until allowed in Android settings")
            return
        }
        // Any result can complete a pending web-capture request: the startup microphone prompt and a
        // page's capture request can overlap, and only resolving requestCode 2 left the page's
        // request dangling forever - the page saw no grant and dictation never recovered.
        val allGranted = grantResults.isNotEmpty() && grantResults.all { it == android.content.pm.PackageManager.PERMISSION_GRANTED }
        val req = pendingWebRequest
        if (req != null && allGranted &&
            permissions.contains(android.Manifest.permission.RECORD_AUDIO)
        ) {
            pendingWebRequest = null
            val asked = pendingWebResources
            pendingWebResources = null
            val asked_ = asked?.takeIf { it.isNotEmpty() }
                ?: arrayOf(android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE)
            // Only grant what the app holds RIGHT NOW. A page that asked for audio+video but whose
            // camera prompt was refused must not be handed VIDEO_CAPTURE: Chromium treats a grant
            // covering an unheld Android permission as invalid and fails the whole request, so an
            // audio-only attempt would end in a capture error.
            val toGrant = asked_.filter { res ->
                when (res) {
                    android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE ->
                        checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                            android.content.pm.PackageManager.PERMISSION_GRANTED
                    android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE ->
                        checkSelfPermission(android.Manifest.permission.CAMERA) ==
                            android.content.pm.PackageManager.PERMISSION_GRANTED
                    else -> false
                }
            }.toTypedArray()
            if (toGrant.isEmpty()) {
                req.deny()
                Guest.line("web: pending capture DENIED - no Android permission held for " + asked_.joinToString(","))
                return
            }
            if (toGrant.contains(android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE)) {
                requestCaptureAudioFocus()
            }
            req.grant(toGrant)
            Guest.line("web: pending capture granted after requestCode $requestCode (" + toGrant.joinToString(",") + ")")
        } else if (req != null && requestCode == 2) {
            pendingWebRequest = null
            pendingWebResources = null
            req.deny()
            Guest.line("web: capture denied by the user")
        }
    }
}

private fun rewriteUnits(css: String, widthPx: Int, heightPx: Int, density: Float): String =
    UnitLength.replace(css) { m ->
        val n = m.groupValues[1].toDoubleOrNull() ?: return@replace m.value
        val of = when (m.groupValues[2]) {
            "vmin" -> minOf(widthPx, heightPx)
            "vmax" -> maxOf(widthPx, heightPx)
            "vw", "svw", "lw", "lvw", "dvw" -> widthPx
            else -> heightPx
        }
        "${Math.round(n / 100.0 * of / density.toDouble())}px"
    }

private val UnitLength =
    Regex("(-?[0-9]*\\.?[0-9]+)(dvh|svh|lvh|vh|dvw|svw|lw|lvw|vw|vmin|vmax)(?![a-zA-Z0-9-])")

/**
 * Fetches a page-initiated download with the WebView's own cookies and writes it into the public
 * Downloads collection.
 *
 * DownloadManager cannot be used: it runs in `com.android.providers.downloads`, a different process
 * with a different cookie jar. Pi Pocket authenticates every request with an owner cookie/token, so
 * a DownloadManager fetch comes back as the login redirect. It also receives relative URLs from the
 * page (`download?path=/root/x.md`) that it has no base to resolve against.
 */
private fun downloadInApp(
    activity: WebActivity,
    url: String,
    userAgent: String?,
    contentDisposition: String?,
    mimeType: String?,
) {
    val name = downloadFileName(url, contentDisposition)
    Thread {
        val ctx = activity.applicationContext
        var conn: java.net.HttpURLConnection? = null
        var pendingUri: android.net.Uri? = null
        var published = false
        try {
            val http = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                if (!userAgent.isNullOrBlank()) setRequestProperty("User-Agent", userAgent)
                android.webkit.CookieManager.getInstance().getCookie(url)?.let {
                    setRequestProperty("Cookie", it)
                }
            }
            conn = http
            val code = http.responseCode
            if (code !in 200..299) {
                Guest.line("download: HTTP $code for $url")
                toastOn(activity, "Download failed: HTTP $code")
                return@Thread
            }
            val type = http.contentType?.substringBefore(';')?.takeIf { it.isNotBlank() }
                ?: mimeType?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name)
                put(android.provider.MediaStore.Downloads.MIME_TYPE, type)
                put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw java.io.IOException("MediaStore refused the insert")
            pendingUri = uri
            val bytes = resolver.openOutputStream(uri)?.use { out ->
                http.inputStream.use { it.copyTo(out) }
            } ?: throw java.io.IOException("could not open $uri for writing")
            resolver.update(
                uri,
                android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Downloads.IS_PENDING, 0)
                },
                null, null,
            )
            published = true
            Guest.line("download: saved Download/$name (${bytes} bytes, $type)")
            toastOn(activity, "Saved to Download/$name")
        } catch (e: Throwable) {
            Guest.line("download failed: ${e.javaClass.simpleName}: ${e.message}")
            toastOn(activity, "Download failed: ${e.message}")
        } finally {
            // A half-written IS_PENDING row is retained by MediaStore until it expires, and a live
            // HttpURLConnection keeps its socket. Clean both up unless the row was published.
            if (!published) {
                pendingUri?.let { u ->
                    runCatching { ctx.contentResolver.delete(u, null, null) }
                }
            }
            runCatching { conn?.disconnect() }
        }
    }.start()
}

/** A legal, human filename: Content-Disposition first, then the `path=` query, then the URL tail. */
private fun downloadFileName(url: String, contentDisposition: String?): String {
    val fromHeader = Regex("filename\\*?=(?:UTF-8'')?\"?([^\";]+)\"?", RegexOption.IGNORE_CASE)
        .find(contentDisposition ?: "")?.groupValues?.get(1)
    val fromQuery = runCatching {
        java.net.URI(url).rawQuery?.split('&')
            ?.firstOrNull { it.startsWith("path=") }
            ?.substringAfter("path=")
            ?.let { java.net.URLDecoder.decode(it, "UTF-8") }
            ?.substringAfterLast('/')
    }.getOrNull()
    val fromPath = runCatching { java.net.URI(url).path?.substringAfterLast('/') }.getOrNull()
    val raw = (fromHeader ?: fromQuery ?: fromPath)?.trim().orEmpty()
    val safe = raw.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_', '.')
    return safe.ifBlank { "pocket-download" }
}

private fun toastOn(activity: android.app.Activity, text: String) {
    activity.runOnUiThread {
        android.widget.Toast.makeText(activity, text, android.widget.Toast.LENGTH_LONG).show()
    }
}
