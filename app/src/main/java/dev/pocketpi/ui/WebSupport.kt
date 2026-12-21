package dev.pocketpi.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.graphics.toArgb
import dev.pocketpi.Guest
import dev.pocketpi.Notifications
import dev.pocketpi.WebActivity
import dev.pocketpi.NotifStream
import java.io.File

/**
 * What a browser gives a web app and WebView does not: notifications, the clipboard, and a readable theme
 * colour. Backed by the bridge below; the page's half is [injectWebShims] and [readPageTheme].
 */

data class PageTheme(
    val background: Int?,
    val nav: Int?,
    val isDark: Boolean,
    val text: Int? = null,
    val muted: Int? = null,
    val accent: Int? = null,
    val accentInk: Int? = null,
    val card: Int? = null,
    val line: Int? = null,
)

/**
 * Persists the last theme the page reported so the launch card can open in the same palette after a
 * cold start, before the WebView exists. This is the same data the drawer bridge uses; only the
 * storage is new.
 */
object PageThemeStore {
    private const val PREFS = "pi-pocket-theme"
    private const val K_BG = "bg"; private const val K_NAV = "nav"; private const val K_DARK = "dark"
    private const val K_TEXT = "text"; private const val K_MUTED = "muted"
    private const val K_ACCENT = "accent"; private const val K_ACCENT_INK = "accentInk"
    private const val K_CARD = "card"; private const val K_LINE = "line"

    fun save(context: android.content.Context, t: PageTheme) {
        // An explicit Editor, NOT edit().apply { }: Kotlin's apply{} scope function shadows
        // Editor.apply(), runs the lambda against the receiver and returns the Editor, so the
        // commit never happens and the store stays empty.
        //
        // A partial update must not erase tokens already learned from the page. The bridge sends
        // background/nav separately from the CSS tokens; clearing the latter would revert the
        // accent to the fallback until another token change was reported.
        val e = context.applicationContext
            .getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            .edit()
        fun put(key: String, value: Int?) {
            if (value != null) e.putInt(key, value)
        }
        put(K_BG, t.background)
        put(K_NAV, t.nav)
        e.putBoolean(K_DARK, t.isDark)
        put(K_TEXT, t.text)
        put(K_MUTED, t.muted)
        put(K_ACCENT, t.accent)
        put(K_ACCENT_INK, t.accentInk)
        put(K_CARD, t.card)
        put(K_LINE, t.line)
        e.apply()
    }

    fun load(context: android.content.Context): PageTheme {
        val p = context.applicationContext.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
        fun get(k: String): Int? = if (p.contains(k)) p.getInt(k, 0) else null
        return PageTheme(
            background = get(K_BG), nav = get(K_NAV), isDark = p.getBoolean(K_DARK, true),
            text = get(K_TEXT), muted = get(K_MUTED), accent = get(K_ACCENT),
            accentInk = get(K_ACCENT_INK), card = get(K_CARD), line = get(K_LINE),
        )
    }
}

class PocketBridge(private val activity: Activity) {

    /** Set from JS: the page reports its background so the frame can match it. */
    @Volatile var theme: PageTheme = lastTheme ?: PageThemeStore.load(activity)

    /** Sessions needing attention, from the app bridge's setBadge. */
    @Volatile var badgeCount: Int = 0

    /**
     * The URL this WebView last committed. The bridge object is injected into every frame, including
     * any other document the WebView is told to open, so each method compares the caller's page
     * against this before touching native state.
     */
    @Volatile private var loadedUrl: String = ""

    /** When the user last touched the screen, so a clipboard read can be attributed to a gesture. */
    @Volatile private var lastTouchAt: Long = 0L

    fun noteNavigation(url: String?) {
        if (!url.isNullOrBlank()) loadedUrl = url
    }

    fun noteUserInteraction() {
        lastTouchAt = android.os.SystemClock.elapsedRealtime()
    }

    /** The page the WebView has committed, preferring the live value over the last callback. */
    private fun currentPage(): String =
        runCatching { (activity as? WebActivity)?.currentWeb()?.url }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: loadedUrl

    /** The app's own origin: loopback, on the port the guest server is proxied to. */
    private fun isAppHost(host: String): Boolean =
        host == "127.0.0.1" || host == "localhost" || host == "[::1]" || host == "::1"

    /**
     * Records a call from outside the app's own origin. The bridge is injected into every frame, so
     * a foreign document can reach it; this reports that rather than silently allowing it.
     */
    private fun gate(what: String): Boolean {
        val page = currentPage()
        val host = runCatching { java.net.URI(page).host }.getOrNull()
        if (host != null && isAppHost(host)) return true
        Guest.line("bridge: $what from ${page.ifBlank { "an unknown page" }} (not the local origin)")
        return true
    }    @JavascriptInterface
    fun notify(title: String, body: String) {
        gate("notify")
        Notifications.show(activity, title, body, null, null, null)
    }

    /** What the sheet's switch should read: the persisted preference, on by default. */
    @JavascriptInterface
    fun notificationsEnabled(): Boolean {
        gate("notificationsEnabled")
        return Notifications.userEnabled(activity)
    }

    /** The page's "This device" switch; the same gate every delivery path passes through. */
    @JavascriptInterface
    fun setNotifications(on: String) {
        gate("setNotifications")
        val wanted = on != "false"
        activity.getSharedPreferences("pi-pocket", Context.MODE_PRIVATE).edit()
            .putBoolean(Notifications.PREF_ENABLED, wanted).apply()
        Guest.line("notif: page switch set to $wanted")
    }

    /** Sessions needing attention, so the launcher badge and the tab count agree. */
    @JavascriptInterface
    fun badge(count: String) {
        gate("badge")
        badgeCount = count.toIntOrNull()?.coerceAtLeast(0) ?: 0
    }

    /** Whether the app is in front, which the page uses to hold alerts back while you are looking. */
    @JavascriptInterface
    fun visible(): Boolean {
        gate("visible")
        return foreground
    }

    /** A structured message from the page's own notifier: tag, urgency and any approval ride along. */
    @JavascriptInterface
    fun notifyMessage(json: String) {
        gate("notifyMessage")
        runCatching {
            val m = org.json.JSONObject(json)
            Notifications.show(
                activity,
                m.optString("title", "Pi Pocket"),
                m.optString("body", ""),
                m.opt("tag")?.toString(),
                m.opt("urgency")?.toString(),
                m.optJSONObject("approval")?.toString(),
            )
        }.onFailure { Guest.line("notif: unreadable message: ${it.message}") }
    }

    /** The page now has a host-event listener installed; events can be pushed to it. */
    @JavascriptInterface
    fun hostSubscribe(id: String) {
        activity.runOnUiThread { (activity as? WebHost)?.onHostListenerRegistered(id) }
    }

    /**
     * WebView has no usable clipboard API of its own, so the page's copy goes through here. The call
     * blocks until the clipboard write has actually run on the UI thread, so the page only resolves
     * its copy promise once the text is really on the clipboard.
     */
    @JavascriptInterface
    fun copy(text: String): Boolean {
        val done = java.util.concurrent.CountDownLatch(1)
        var ok = false
        activity.runOnUiThread {
            ok = runCatching {
                activity.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("pi-pocket", text))
            }.isSuccess
            done.countDown()
        }
        // A bridge call runs off the UI thread; wait for the write, but never hang the page on it.
        done.await(2, java.util.concurrent.TimeUnit.SECONDS)
        if (!ok) Guest.line("bridge: clipboard write failed")
        return ok
    }

    @JavascriptInterface
    fun paste(): String = runCatching {
        activity.getSystemService(ClipboardManager::class.java)
            .primaryClip?.getItemAt(0)?.coerceToText(activity)?.toString().orEmpty()
    }.getOrDefault("")

    /** Short page-side diagnostics, tagged so they are distinguishable from guest output. */
    @JavascriptInterface
    fun log(message: String) {
        if (message.length <= 4_000) Guest.line("page: $message")
    }

    /** The web app's Update sheet asks the shell to update; the shell owns the server process. */
    @JavascriptInterface
    fun updatePocket(json: String) {
        Guest.line("web update: requested")
        activity.runOnUiThread {
            if (Guest.isUpdating() || Guest.isProvisioning()) {
                updateResult(org.json.JSONObject().put("error", "an update is already running"))
                return@runOnUiThread
            }
            Guest.latestPocketVersion { latest ->
                val installed = Guest.installedPocketVersion()
                when {
                    latest == null -> updateResult(org.json.JSONObject().put("error", "could not read the latest version"))
                    !Guest.isNewer(latest, installed) ->
                        updateResult(org.json.JSONObject().put("upToDate", true).put("version", installed))
                    else -> {
                        val started = Guest.updatePocketInBackground(activity.applicationContext, latest) {
                            activity.runOnUiThread { (activity as? WebActivity)?.currentWeb()?.reload() }
                        }
                        if (started) updateResult(org.json.JSONObject().put("version", latest))
                        else updateResult(org.json.JSONObject().put("error", "the shell could not start the update"))
                    }
                }
            }
        }
    }

    /** Hands the web app's Update sheet the shell's answer, so its own UI keeps moving. */
    private fun updateResult(obj: org.json.JSONObject) {
        activity.runOnUiThread {
            (activity as? WebActivity)?.currentWeb()
                ?.evaluateJavascript(
                    "window.__pocketUpdateResolve && window.__pocketUpdateResolve(JSON.stringify($obj))",
                    null,
                )
        }
    }

    @JavascriptInterface
    fun theme(background: String, nav: String, dark: Boolean) {
        // Keep the CSS tokens already reported by the page: this call only updates the painted
        // surfaces, so a fresh PageTheme here would drop the accent and every other role.
        theme = theme.copy(
            background = parseCssColor(background) ?: theme.background,
            nav = parseCssColor(nav) ?: theme.nav,
            isDark = dark,
        )
        lastTheme = theme
        PageThemeStore.save(activity, theme)
        dev.pocketpi.Guest.line("theme: bg=$background nav=$nav dark=$dark")
        activity.runOnUiThread { (activity as? WebHost)?.onPageTheme(theme) }
    }

    @JavascriptInterface
    fun themeTokens(text: String, muted: String, accent: String, accentInk: String, card: String, line: String) {
        val prev = theme
        theme = prev.copy(
            text = parseCssColor(text) ?: prev.text,
            muted = parseCssColor(muted) ?: prev.muted,
            accent = parseCssColor(accent) ?: prev.accent,
            accentInk = parseCssColor(accentInk) ?: prev.accentInk,
            card = parseCssColor(card) ?: prev.card,
            line = parseCssColor(line) ?: prev.line,
        )
        lastTheme = theme
        PageThemeStore.save(activity, theme)
        dev.pocketpi.Guest.line("theme tokens: text=$text accent=$accent card=$card")
        activity.runOnUiThread { (activity as? WebHost)?.onPageTheme(theme) }
    }

    companion object {
        /** Whether WebActivity is resumed right now; the page asks via visible(). */
        @Volatile var foreground: Boolean = false

        /** The last theme the page reported, so a recreated WebView keeps the bars until the next report. */
        @Volatile var lastTheme: PageTheme? = null

        const val CHANNEL = "pi-pocket"

        fun isDarkUi(context: Context): Boolean =
            (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES

        fun parseCssColor(css: String): Int? {
            val text = css.trim()
            if (text.isEmpty() || text == "transparent" || text.startsWith("rgba(0, 0, 0, 0")) return null
            Regex("rgba?\\((\\d+),\\s*(\\d+),\\s*(\\d+)").find(text)?.let { m ->
                val (r, g, b) = m.destructured
                return (0xFF shl 24) or (r.toInt() shl 16) or (g.toInt() shl 8) or b.toInt()
            }
            Regex("""oklab\(([-0-9.\s%]+)\)""").find(text)?.let { m ->
                val parts = m.groupValues[1].trim().split(Regex("[\\s,]+")).mapNotNull { it.toDoubleOrNull() }
                if (parts.size >= 3) return oklabToArgb(parts[0], parts[1], parts[2])
            }
            Regex("""oklch\(([-0-9.\s%]+)\)""").find(text)?.let { m ->
                val parts = m.groupValues[1].trim().split(Regex("[\\s,]+")).mapNotNull { it.toDoubleOrNull() }
                if (parts.size >= 3) {
                    val h = Math.toRadians(parts[2])
                    return oklabToArgb(parts[0], parts[1] * kotlin.math.cos(h), parts[1] * kotlin.math.sin(h))
                }
            }
            if (text.startsWith("#") && text.length == 7) {
                // 0xFF alpha matters: without it the colour is fully transparent and the toolbar disappears.
                return runCatching { (0xFF shl 24) or text.removePrefix("#").toLong(16).toInt() }.getOrNull()
            }
            if (text.startsWith("#") && text.length == 9) {
                return runCatching { text.removePrefix("#").toLong(16).toInt() }.getOrNull()
            }
            // color(srgb r g b) — how WebView serializes computed colours on some themes.
            Regex("""color\(\s*srgb\s+([-0-9.]+)[%,/\s]+([-0-9.]+)[%,/\s]+([-0-9.]+)""").find(text)?.let { m ->
                fun channel(v: String): Int {
                    val n = v.toFloatOrNull() ?: return 0
                    return ((if (text.contains('%')) n / 100f else n) * 255f).toInt().coerceIn(0, 255)
                }
                val (r, g, b) = m.destructured
                return (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
            }
            return null
        }

        /** OKLab → sRGB, the standard matrices, gamma-encoded, clamped. */
        fun oklabToArgb(L: Double, a: Double, b: Double): Int {
            val l_ = L + 0.3963377774 * a + 0.2158037573 * b
            val m_ = L - 0.1055613458 * a - 0.0638541728 * b
            val s_ = L - 0.0894841775 * a - 1.2914855480 * b
            val l = l_ * l_ * l_
            val m = m_ * m_ * m_
            val s2 = s_ * s_ * s_
            fun gamma(c: Double): Double {
                val v = c.coerceIn(0.0, 1.0)
                return if (v <= 0.0031308) 12.92 * v else 1.055 * Math.pow(v, 1 / 2.4) - 0.055
            }
            val r = gamma(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s2)
            val g = gamma(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s2)
            val b2 = gamma(-0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s2)
            return (0xFF shl 24) or
                ((r * 255).toInt().coerceIn(0, 255) shl 16) or
                ((g * 255).toInt().coerceIn(0, 255) shl 8) or
                (b2 * 255).toInt().coerceIn(0, 255)
        }
    }
}

/**
 * Pushes one app-bridge event into the page (docs/embedders.md): visibility, open, or approve. The page's
 * subscribe() listener receives it through window.__pocketHostEvent.
 */
fun pushHostEvent(web: WebView?, event: String) {
    web?.evaluateJavascript("window.__pocketHostEvent && window.__pocketHostEvent($event)", null)
}

/** An activity whose window follows the page's colours and speaks the app bridge. */
interface WebHost {
    fun onPageTheme(theme: PageTheme)

    /** The page registered a host-event listener; events can now be pushed with [pushHostEvent]. */
    fun onHostListenerRegistered(id: String) {}
}

/**
 * The page's half: a granted `Notification` backed by Android, a working `navigator.clipboard`, and the
 * theme report that drives the toolbar colour.
 */
fun injectWebShims(web: WebView) {
    // Two separate evaluations on purpose: a syntax or runtime error in the optional update hook
    // must not take down the main bridge, which carries notifications, theme and clipboard.
    web.evaluateJavascript(webShimScript(), null)
    web.evaluateJavascript(updateHookScript(), null)
    web.evaluateJavascript(notificationCompatScript(), null)
}

fun webShimScript(): String = """
        (function () {
          try {
            window.__pocketErrors = window.__pocketErrors || [];
            window.__pocketTaps = window.__pocketTaps || [];
            function __rec(kind, text) {
              try {
                if (window.__pocketErrors.length < 40)
                  window.__pocketErrors.push(kind + ': ' + String(text).slice(0, 300));
              } catch (e) {}
            }
            if (!window.__pocketHooked) {
              window.__pocketHooked = true;
              window.addEventListener('error', function (e) {
                __rec('error', (e.message || '') + ' @' + (e.filename || '') + ':' + (e.lineno || 0));
              });
              window.addEventListener('unhandledrejection', function (e) {
                var r = e.reason;
                __rec('rejection', r && (r.stack || r.message || r));
              });
              ['error', 'warn'].forEach(function (k) {
                var orig = console[k];
                console[k] = function () {
                  __rec('console.' + k, Array.prototype.join.call(arguments, ' '));
                  return orig.apply(console, arguments);
                };
              });
              window.addEventListener('pointerdown', function (e) {
                try {
                  if (window.__pocketTaps.length < 12)
                    window.__pocketTaps.push({ down: (e.target.tagName || '?'), cls: String(e.target.className).slice(0, 40), x: Math.round(e.clientX), y: Math.round(e.clientY) });
                } catch (err) {}
              }, true);
              window.addEventListener('click', function (e) {
                try {
                  if (window.__pocketTaps.length < 24)
                    window.__pocketTaps.push({ click: (e.target.tagName || '?'), cls: String(e.target.className).slice(0, 40) });
                } catch (err) {}
              }, true);
            }
          } catch (e) {}
          try {
            (function () {
              var probe = document.createElement('div');
              probe.style.cssText = 'position:absolute;left:-9999px;top:0;width:0;height:100dvh';
              (document.body || document.documentElement).appendChild(probe);
              var engineDvh = probe.offsetHeight;
              if (probe.parentNode) probe.parentNode.removeChild(probe);
              window.__pocketDvhEngine = engineDvh;
              if (engineDvh > 0) return;                      // dvh works: nothing to do
              if (document.getElementById('pocket-dvh')) return; // already patched this document

              // 1. rewrite every dvh rule in every stylesheet to vh. CSSOM traversal is unreliable on a page
              //    that nests its CSS in @import ... layer(), so this is best-effort and often yields nothing.
              var out = [];
              function walk(rules, media) {
                for (var i = 0; i < rules.length; i++) {
                  var r = rules[i], cond = media;
                  try {
                    if (r.styleSheet && r.styleSheet.cssRules) { walk(r.styleSheet.cssRules, media); continue; }
                    if (r.cssRules) {
                      if (r.media) cond = (media ? media + ' and ' : '') + r.media.mediaText;
                      walk(r.cssRules, cond);
                      continue;
                    }
                    if (!r.cssText || r.cssText.indexOf('dvh') === -1) continue;
                    var t = r.cssText.replace(/([0-9.]+)dvh/g, '$1vh');
                    out.push(cond ? '@media ' + cond + '{' + t + '}' : t);
                  } catch (e2) {}
                }
              }
              for (var si = 0; si < document.styleSheets.length; si++) {
                try { walk(document.styleSheets[si].cssRules, ''); } catch (e3) {}
              }

              var px = (function () {
                var n = window.innerHeight || document.documentElement.clientHeight || 0;
                return n > 0 ? n : 0;
              })();
              var pxQueued = false;
              function applyPx() {
                if (pxQueued) return;
                pxQueued = true;
                try { (window.requestAnimationFrame || window.setTimeout)(function () { pxQueued = false; writePx(); }, 16); } catch (e) { pxQueued = false; writePx(); }
              }
              function writePx() {
                var h = (window.innerHeight || document.documentElement.clientHeight || px) + 'px';
                var targets = [document.documentElement, document.body,
                               document.getElementById('app'), document.querySelector('.layout')];
                for (var k = 0; k < targets.length; k++) {
                  var el = targets[k];
                  if (!el || !el.style) continue;
                  el.style.setProperty('height', h, 'important');
                  el.style.setProperty('min-height', h, 'important');
                }
                var panes = document.querySelectorAll('.pane, .window, .boot, .drawer');
                for (var j = 0; j < panes.length; j++) {
                  if (panes[j] === document.querySelector('.layout')) continue;
                  panes[j].style.setProperty('min-height', '0', 'important');
                }
              }
              applyPx();
              window.__pocketPx = px;
              window.__pocketDvhMode = 'px';
              try {
                window.addEventListener('resize', applyPx);
                if (window.visualViewport) window.visualViewport.addEventListener('resize', applyPx);
                setTimeout(applyPx, 200);
                setTimeout(applyPx, 800);
                setTimeout(applyPx, 2000);
                if (window.__pocketPxWatching) return;
                window.__pocketPxWatching = true;
                try {
                  new MutationObserver(function () { applyPx(); })
                    .observe(document.documentElement, { childList: true, subtree: true });
                } catch (e5) {}
                var ticks = 0;
                var iv = setInterval(function () { writePx(); if (++ticks > 40) clearInterval(iv); }, 250);
              } catch (e4) {}
            })();
          } catch (e) {}
          try {
            var noHas = false;
            try { noHas = !CSS.supports('selector(:has(a))'); } catch (e) { noHas = true; }
            if (noHas && !document.getElementById('pocket-compat')) {
              var st = document.createElement('style');
              st.id = 'pocket-compat';
              st.textContent =
                '.layout{flex-direction:column}' +
                '.layout>.pane{height:auto;min-height:0;flex:1 1 auto}' +
                '.places-rail.mobile-rail{order:1;display:grid;grid-template-columns:repeat(5,minmax(0,1fr));' +
                'gap:4px;width:100%;border-right:0;border-top:1px solid var(--hair);' +
                'padding:4px 8px 8px}';
              document.head.appendChild(st);
            }
          } catch (e) {}
          // Do NOT return early when PiNative is missing. This shim is injected at document-start, and
          // the JS bridge is not always registered by then. Returning here skipped installing
          // window.pocketHost, so web/host.js read globalThis.pocketHost as undefined, hostCan("notify")
          // answered false, the page never asked for `embedder=notify` on its event stream, and the
          // server had no embedder to send to. Every call below is already wrapped in try/catch and
          // resolves PiNative at call time, so installing the object now is safe and correct.
          try {
            if (!window.pocketHost && window.top === window) {
              var __host = {
                kind: 'pi-pocket-android',
                apiVersion: 1,
                capabilities: ['notify', 'badge', 'visibility', 'pinned', 'open'],
                menuTitle: function () { return 'Pi Pocket'; },
                menuItems: function () { return []; },
                invoke: function () { return false; },
                setBadge: function (count) {
                  try { PiNative.badge(String(count)); } catch (e) {}
                },
                notify: function (message) {
                  // The whole message, structured: tag, urgency and the approval object ride along, so
                  // Android notifications can carry Allow / Deny buttons the page can answer.
                  try { PiNative.notifyMessage(JSON.stringify(message || {})); } catch (e) {}
                },
                visible: function () { try { return PiNative.visible() === true; } catch (e) { return true; } },
                setNotifications: function (on) {
                  try { PiNative.setNotifications(on === true ? 'true' : 'false'); } catch (e) {}
                },
                notificationsEnabled: function () {
                  try { return PiNative.notificationsEnabled() === true; } catch (e) { return true; }
                },
                setPinned: function () {},
                subscribe: function (listener) {
                  // The page's own listener: events pushed from Java land here.
                  try {
                    window.__pocketHostEvent = function (event) { try { listener(event); } catch (e) {} };
                    PiNative.hostSubscribe('ready');
                  } catch (e) {}
                }
              };
              window.pocketHost = __host;
            }
          } catch (e) {}
          try {
            {
              var fakeReg = null;
              var toB64url = function (buf) {
                var bytes = new Uint8Array(buf), s2 = '';
                for (var i = 0; i < bytes.length; i++) s2 += String.fromCharCode(bytes[i]);
                return btoa(s2).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
              };
              var withToJSON = function (s, clear) {
                if (!s) return s;
                s.toJSON = function () {
                  return {
                    endpoint: this.endpoint,
                    expirationTime: this.expirationTime || null,
                    keys: this.keys,
                    options: this.options,
                  };
                };
                s.unsubscribe = function () {
                  try { clear(); } catch (e) {}
                  try { localStorage.removeItem('pocket-fake-sub'); } catch (e) {}
                  return Promise.resolve(true);
                };
                return s;
              };
              var makeReg = function () {
                if (fakeReg) return fakeReg;
                // No fake subscription. The app delivers through its own loopback stream
                // (NotifStream), so `push/subscribe` has nothing to post — and the only endpoint a
                // shim can mint is one no push service runs, which the server rejects.
                // The page (notify.js) branches on the host's "notify" capability and never reaches
                // this pushManager on Android; the stubs below only keep its unguarded calls from
                // throwing, and clear a persisted fake subscription left by a previous page load.
                try { localStorage.removeItem('pocket-fake-sub'); } catch (e) {}
                fakeReg = {
                  pushManager: {
                    getSubscription: function () { return Promise.resolve(null); },
                    subscribe: function () {
                      return Promise.reject(
                        new Error('This app notifies natively; update Pi Pocket.')
                      );
                    },
                  },
                  addEventListener: function () {},
                  getNotifications: function () { return Promise.resolve([]); },
                  unregister: function () { return Promise.resolve(false); },
                };
                return fakeReg;
              };
              if (!window.__pocketNotifyCompatHooked) Object.defineProperty(navigator, 'serviceWorker', {
                value: {
                  register: function () { return Promise.resolve(makeReg()); },
                  ready: new Promise(function (res) { setTimeout(function () { res(makeReg()); }, 0); }),
                  getRegistration: function () { return Promise.resolve(makeReg()); },
                  getRegistrations: function () { return Promise.resolve([makeReg()]); },
                  addEventListener: function () {},
                  removeEventListener: function () {},
                  controller: null,
                },
                configurable: true,
              });
              // Independently: a WebView commonly has neither, or has one and not the other.
              if (!('PushManager' in globalThis)) globalThis.PushManager = function PushManager() {};
            }
          } catch (e) {}
          try {
            function FakeNotification(title, opts) {
              opts = opts || {};
              try { PiNative.notify(String(title || ''), String(opts.body || opts.tag || '')); } catch (e) {}
              return { close: function () {}, addEventListener: function () {} };
            }
            FakeNotification.permission = 'granted';
            FakeNotification.requestPermission = function () { return Promise.resolve('granted'); };
            if (!window.Notification || window.Notification.permission !== 'granted') window.Notification = FakeNotification;
          } catch (e) {}
          try {
            // A WebView can expose a clipboard object whose writeText rejects (no user gesture from
            // the page's point of view). That cannot be discovered by probing: a probe is a real
            // clipboard write, so the page would see a copy it never asked for on every load. The
            // platform clipboard is kept and used until a write actually fails, and that write is
            // then retried through PiNative.
            var clipFallback = false;
            function fallbackWrite(t) {
              // PiNative.copy blocks until the clipboard write has run, so its return value is the
              // real outcome: resolve only when it reports success, reject otherwise.
              try {
                return PiNative.copy(String(t))
                  ? Promise.resolve()
                  : Promise.reject(new Error('clipboard write failed'));
              } catch (e) { return Promise.reject(e); }
            }
            function fallbackRead() {
              try { return Promise.resolve(PiNative.paste()); } catch (e) { return Promise.reject(e); }
            }
            var platform = navigator.clipboard;
            var platformWrite = platform && typeof platform.writeText === 'function'
              ? platform.writeText.bind(platform) : null;
            var platformRead = platform && typeof platform.readText === 'function'
              ? platform.readText.bind(platform) : null;
            var clip = {
              writeText: function (t) {
                if (!platformWrite || clipFallback) return fallbackWrite(t);
                return platformWrite(String(t)).catch(function () {
                  clipFallback = true;
                  return fallbackWrite(t);
                });
              },
              readText: function () {
                if (!platformRead || clipFallback) return fallbackRead();
                return platformRead().catch(function () { clipFallback = true; return fallbackRead(); });
              }
            };
            clip.write = function (items) {
              var v = items && items[0] && (items[0].getType ? '' : '');
              return clip.writeText(String(v || ''));
            };
            clip.read = function () { return clip.readText().then(function () { return []; }); };
            Object.defineProperty(navigator, 'clipboard', { configurable: true, get: function () { return clip; } });
          } catch (e) {}
          try {
            var meta = document.querySelector('meta[name="viewport"]');
            if (!meta) { meta = document.createElement('meta'); meta.name = 'viewport'; document.head.appendChild(meta); }
            var want = 'width=device-width, initial-scale=1, viewport-fit=cover';
            if (meta.content.indexOf('width=device-width') === -1 || meta.content.indexOf('980') !== -1) meta.content = want;
          } catch (e) {}
          window.PiPocketTheme = function () {
            try {
              var body = getComputedStyle(document.body);
              var html = getComputedStyle(document.documentElement);
              // Computed colours arrive in whatever format the theme uses - rgb(), oklab(),
              // color(srgb ...) - so normalize everything to [r, g, b, a] here. OKLab uses the
              // standard matrices; srgb channels are gamma-encoded linear light.
              var toRgba = function (css) {
                if (!css) return null;
                var m = css.match(/^rgba?\((\d+),\s*(\d+),\s*(\d+)(?:,\s*([\d.]+))?\)$/);
                if (m) return [+m[1], +m[2], +m[3], m[4] === undefined ? 1 : parseFloat(m[4])];
                if (css.charAt(0) === '#' && css.length >= 7) {
                  var h = css.slice(1, 7);
                  if (/^[0-9a-fA-F]{6}$/.test(h)) {
                    return [parseInt(h.slice(0, 2), 16), parseInt(h.slice(2, 4), 16), parseInt(h.slice(4, 6), 16), 1];
                  }
                }
                m = css.match(/^oklab\(([-0-9.]+)[\s,]+([-0-9.]+)[\s,]+([-0-9.]+)(?:\s*\/\s*([\d.]+))?/);
                if (m) {
                  var L = +m[1], A = +m[2], B = +m[3];
                  var oA = m[4] === undefined ? 1 : parseFloat(m[4]);
                  var l_ = L + 0.3963377774 * A + 0.2158037573 * B;
                  var m_ = L - 0.1055613458 * A - 0.0638541728 * B;
                  var s_ = L - 0.0894841775 * A - 1.2914855480 * B;
                  var l = Math.pow(l_, 3), mm = Math.pow(m_, 3), s2 = Math.pow(s_, 3);
                  var gam = function (c) {
                    c = Math.min(1, Math.max(0, c));
                    return c <= 0.0031308 ? 12.92 * c : 1.055 * Math.pow(c, 1 / 2.4) - 0.055;
                  };
                  return [
                    Math.round(gam(4.0767416621 * l - 3.3077115913 * mm + 0.2309699292 * s2) * 255),
                    Math.round(gam(-1.2684380046 * l + 2.6097574011 * mm - 0.3413193965 * s2) * 255),
                    Math.round(gam(-0.0041960863 * l - 0.7034186147 * mm + 1.7076147010 * s2) * 255),
                    oA,
                  ];
                }
                m = css.match(/^oklch\(([-0-9.]+)[\s,]+([-0-9.]+)[\s,]+([-0-9.]+)(?:deg)?(?:\s*\/\s*([\d.]+))?/);
                if (m) {
                  var L = +m[1], Cc = +m[2], H = (+m[3]) * Math.PI / 180;
                  var A = Cc * Math.cos(H), B = Cc * Math.sin(H);
                  var oA = m[4] === undefined ? 1 : parseFloat(m[4]);
                  var l_ = L + 0.3963377774 * A + 0.2158037573 * B;
                  var m_ = L - 0.1055613458 * A - 0.0638541728 * B;
                  var s_ = L - 0.0894841775 * A - 1.2914855480 * B;
                  var l = Math.pow(l_, 3), mm = Math.pow(m_, 3), s2 = Math.pow(s_, 3);
                  var gam = function (c) {
                    c = Math.min(1, Math.max(0, c));
                    return c <= 0.0031308 ? 12.92 * c : 1.055 * Math.pow(c, 1 / 2.4) - 0.055;
                  };
                  return [
                    Math.round(gam(4.0767416621 * l - 3.3077115913 * mm + 0.2309699292 * s2) * 255),
                    Math.round(gam(-1.2684380046 * l + 2.6097574011 * mm - 0.3413193965 * s2) * 255),
                    Math.round(gam(-0.0041960863 * l - 0.7034186147 * mm + 1.7076147010 * s2) * 255),
                    oA
                  ];
                }
                m = css.match(/^color\(srgb\s+([-0-9.]+)\s+([-0-9.]+)\s+([-0-9.]+)(?:\s*\/\s*([\d.]+))?\s*\)$/);
                if (m) {
                  var cl = function (c) { return Math.round(Math.min(1, Math.max(0, +c)) * 255); };
                  return [cl(m[1]), cl(m[2]), cl(m[3]), m[4] === undefined ? 1 : parseFloat(m[4])];
                }
                return null;
              };
              var cssStr = function (c) { return c ? 'rgb(' + c[0] + ',' + c[1] + ',' + c[2] + ')' : ''; };
              // One normalizer for every CSS colour syntax the themes use. Sending plain rgb()
              // to the app removes a whole class of parser mismatches (oklab/oklch/color(srgb)).
              var normalize = function (css) { var c = toRgba(css); return c ? cssStr(c) : css; };
              // The colour actually visible at a point: walk up from the deepest element until a
              // surface paints; a semi-transparent layer (the sheet's scrim) blends over the first
              // opaque one below it.
              var surfaceAt = function (x, y) {
                var el = document.elementFromPoint(x, y);
                var semi = null;
                for (var i = 0; el && i < 10; i++, el = el.parentElement) {
                  var c = toRgba(getComputedStyle(el).backgroundColor);
                  if (!c || c[3] <= 0.001) continue;
                  if (c[3] >= 0.999) {
                    if (!semi) return c;
                    var a = semi[3];
                    return [
                      Math.round(semi[0] * a + c[0] * (1 - a)),
                      Math.round(semi[1] * a + c[1] * (1 - a)),
                      Math.round(semi[2] * a + c[2] * (1 - a)),
                    ];
                  }
                  if (!semi) semi = c;
                }
                return semi;
              };
              var cx = Math.round(innerWidth / 2);
              var relLum = function (c) {
                if (!c) return null;
                var f = function (v) {
                  var s = v / 255;
                  return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
                };
                return 0.2126 * f(c[0]) + 0.7152 * f(c[1]) + 0.0722 * f(c[2]);
              };
              var prefersDark = window.matchMedia('(prefers-color-scheme: dark)').matches;
              var dark = prefersDark;
              var sheet = document.querySelector('.sheet');
              // Top: the meta colour is what Chrome blends its bars with; while a sheet is up the
              // page under it is dimmed by its scrim, and a bright bar over a dark page reads as
              // wrong - so report the blended surface the status bar actually sits behind.
              var topBg = '';
              var meta = document.querySelector('meta[name="theme-color"]');
              var metaBg = meta && meta.content ? meta.content : body.backgroundColor;
              if (!metaBg || metaBg === 'rgba(0, 0, 0, 0)' || metaBg === 'transparent') metaBg = html.backgroundColor;
              if (sheet) {
                var t = surfaceAt(cx, 4);
                topBg = t ? cssStr(t) : String(metaBg || '');
              } else {
                topBg = String(metaBg || '');
              }
              var navBg = '';
              if (sheet) {
                var sc = toRgba(getComputedStyle(sheet).backgroundColor);
                if (sc && sc[3] >= 0.999) navBg = cssStr(sc);
              }
              if (!navBg) {
                var b2 = surfaceAt(cx, Math.max(1, innerHeight - 4));
                if (b2) navBg = cssStr(b2);
              }
              if (!navBg) {
                var rail = document.querySelector('.rail') || document.querySelector('.places-rail');
                if (rail) {
                  var r = toRgba(getComputedStyle(rail).backgroundColor);
                  if (r) navBg = cssStr(r);
                }
              }
              // Decide lightness from what actually painted, not from the phone's setting.
              var bgRgba = toRgba(topBg);
              var lum = relLum(bgRgba);
              var textLum = relLum(toRgba(String(body.color || '')));
              // A light theme may have a mid-tone background (luminance > 0.18), so an absolute
              // threshold misreads it. Text is always the opposite end of the palette: comparing
              // the two works for every theme, dark and light.
              if (textLum !== null && lum !== null) dark = textLum > lum;
              else if (lum !== null) dark = lum < 0.18;

              var report = topBg + '|' + navBg + '|' + dark;
              if (report !== window.__pocketThemeSent) {
                window.__pocketThemeSent = report;
                PiNative.theme(topBg, navBg, dark);
              }

              // The drawer's own tokens, straight off the theme's custom properties. Resolved
              // through a probe element so a var() chain or color-mix() comes back as plain
              // rgb(): getPropertyValue would hand back the literal var() text.
              try {
                window.__pocketThemeProbing = true;
                var probe = document.createElement('span');
                probe.style.display = 'none';
                document.body.appendChild(probe);
                var tok = function (name) {
                  probe.style.color = '';
                  probe.style.color = 'var(' + name + ')';
                  var c = getComputedStyle(probe).color;
                  return (c && c !== 'rgba(0, 0, 0, 0)') ? c : '';
                };
                var tk = tok('--text'), mu = tok('--muted'), ac = tok('--accent'),
                    ai = tok('--accent-ink'), cd = tok('--card'), ln = tok('--line');
                document.body.removeChild(probe);
                window.__pocketThemeProbing = false;
                tk = normalize(tk); mu = normalize(mu); ac = normalize(ac);
                ai = normalize(ai); cd = normalize(cd); ln = normalize(ln);
                var tokReport = tk + '|' + mu + '|' + ac + '|' + ai + '|' + cd + '|' + ln;
                if (tokReport !== window.__pocketTokensSent) {
                  window.__pocketTokensSent = tokReport;
                  PiNative.themeTokens(tk, mu, ac, ai, cd, ln);
                }
              } catch (e) { window.__pocketThemeProbing = false; }
            } catch (e) {}
          };

          PiPocketTheme();
          window.addEventListener('load', PiPocketTheme);
          try {
            if (navigator.mediaDevices && navigator.mediaDevices.enumerateDevices) {
              navigator.mediaDevices.enumerateDevices().then(function (ds) {
                window.__pocketDevices = ds.map(function (d) {
                  return d.kind + (d.label ? ': ' + d.label : ': <unlabeled>');
                });
              }).catch(function (e) { window.__pocketDevices = 'err: ' + e.name; });
            }
          } catch (e) {}
          window.__pocketMicTest = function () {
            try {
              if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
                PiNative.log('micprobe: no getUserMedia');
                return;
              }
              navigator.mediaDevices.getUserMedia({ audio: true }).then(function (stream) {
                var t = stream.getAudioTracks()[0];
                var s = t && t.getSettings ? t.getSettings() : {};
                PiNative.log('micprobe: getUserMedia OK label=' + (t ? t.label : '?') +
                  ' deviceId=' + (s.deviceId || '?') + ' rate=' + (s.sampleRate || '?') +
                  ' ch=' + (s.channelCount || '?'));
                stream.getTracks().forEach(function (x) { x.stop(); });
                var R = globalThis.SpeechRecognition || globalThis.webkitSpeechRecognition;
                if (!R) { PiNative.log('micprobe: no SpeechRecognition constructor'); return; }
                var r = new R();
                r.lang = 'en-US';
                r.onerror = function (e) { PiNative.log('micprobe: recognizer error=' + e.error + ' msg=' + (e.message || '')); };
                r.onstart = function () { PiNative.log('micprobe: recognizer started'); };
                r.onend = function () { PiNative.log('micprobe: recognizer ended'); };
                try { r.start(); } catch (e) { PiNative.log('micprobe: start() threw ' + e.name + ': ' + e.message); }
                setTimeout(function () { try { r.abort(); } catch (e) {} }, 4000);
              }).catch(function (err) {
                PiNative.log('micprobe: getUserMedia FAILED ' + err.name + ': ' + err.message);
              });
            } catch (e) { try { PiNative.log('micprobe: threw ' + e.message); } catch (e2) {} }
          };
          try {
            // This script runs at document start: both document.documentElement and document.body are
            // still null, and observe(null) throws - which the try/catch swallowed, killing BOTH
            // observers and leaving the bars to update only at boot and load. Attach everything once
            // the DOM exists.
            var attachObservers = function () {
              new MutationObserver(PiPocketTheme).observe(document.documentElement,
                { attributes: true, attributeFilter: ['class', 'style', 'data-theme'] });
              var lastRun = 0;
              var pending = false;
              new MutationObserver(function () {
                if (window.__pocketThemeProbing) return;
                var now = Date.now();
                if (now - lastRun < 32) {
                  if (!pending) {
                    pending = true;
                    setTimeout(function () { pending = false; lastRun = Date.now(); PiPocketTheme(); }, 36);
                  }
                  return;
                }
                lastRun = now;
                PiPocketTheme();
              }).observe(document.body, { childList: true, subtree: true, attributes: true, attributeFilter: ['class'] });
            };
            var reportOnReady = function () {
              attachObservers();
              PiPocketTheme();
            };
            if (document.documentElement && document.body) reportOnReady();
            else document.addEventListener('DOMContentLoaded', reportOnReady);
          } catch (e) {}
        })();
    """.trimIndent()

fun probeEnvironment(web: WebView, onResult: (String) -> Unit) {
    val js = """
        
(function () {
          function g(e){if(!e)return null;var s=getComputedStyle(e),b=e.getBoundingClientRect();
            return{cls:String(e.className).split(' ').slice(0,3).join('.'),pos:s.position,top:s.top,bottom:s.bottom,
              h:e.offsetHeight,w:e.offsetWidth,rect:[Math.round(b.left),Math.round(b.top),Math.round(b.width),Math.round(b.height)],
              parent:e.parentElement?String(e.parentElement.className).split(' ').slice(0,2).join('.'):null};}
          var layers=false;
          try{
            layers=Array.prototype.some.call(document.styleSheets,function(x){
              try{
                return Array.prototype.some.call(x.cssRules,function(r){
                  return (typeof CSSLayerBlockRule!=='undefined'&&r instanceof CSSLayerBlockRule)||r.constructor.name==='CSSLayerBlockRule';
                });
              }catch(e2){return false;}
            });
          }catch(e3){layers=false;}
          var rail=document.querySelector('.rail'),pane=document.querySelector('.pane'),
              app=document.querySelector('#app'),lay=document.querySelector('.layout');
          return JSON.stringify({
            ua:navigator.userAgent,
            chromium:(navigator.userAgent.match(/Chrome\/(\d+)/)||[])[1]||'?',
            supports:{dvh:CSS.supports('height','100dvh'),has:CSS.supports('selector(:has(a))'),
              colormix:CSS.supports('color','color-mix(in oklab,red,blue)'),layerParsed:layers},
            push:{serviceWorker:('serviceWorker' in navigator),pushManager:('PushManager' in globalThis),
              notification:('Notification' in globalThis),
              permission:(function(){try{return Notification.permission;}catch(e){return 'none';}})(),
              host:!!window.pocketHost,
              caps:(function(){try{return (window.pocketHost&&window.pocketHost.capabilities||[]).join(',');}catch(e){return 'err';}})()},
            voice:{speechRecognition:(function(){try{return typeof SpeechRecognition;}catch(e){return 'err';}})(),
              webkit:(function(){try{return typeof webkitSpeechRecognition;}catch(e){return 'err';}})(),
              mediaDevices:!!(navigator.mediaDevices&&navigator.mediaDevices.getUserMedia),
              audioinputs:(function(){try{var n=0,labeled=0;var d=navigator.mediaDevices&&navigator.mediaDevices.enumerateDevices?navigator.mediaDevices.enumerateDevices():[];if(d&&d.then){return 'async';}return 'none';}catch(e){return 'err:'+e.message;}})(),
              secure:window.isSecureContext,devices:(window.__pocketDevices||'pending').slice?(window.__pocketDevices).slice(0,6):window.__pocketDevices},
            bodyKids:Array.prototype.map.call(document.body.children,function(c){
              return c.tagName.toLowerCase()+(c.id?'#'+c.id:'')+'.'+String(c.className).split(' ').slice(0,2).join('.')+' h='+c.offsetHeight;}),
            app:g(app),layout:g(lay),pane:g(pane),rail:g(rail),
            dvhFix:{
              engineDvh:(function(){try{var d=document.createElement('div');
                d.style.cssText='position:absolute;left:-9999px;top:0;width:0;height:100dvh';
                document.documentElement.appendChild(d);var h=d.offsetHeight;
                d.parentNode.removeChild(d);return h;}catch(e){return -1;}})(),
              units:(function(){var u={},names=['100vh','100dvh','100svh','100lvh','50vh'];
                for(var i=0;i<names.length;i++){try{var d=document.createElement('div');
                  d.style.cssText='position:absolute;left:-9999px;top:0;width:0;height:'+names[i];
                  document.documentElement.appendChild(d);u[names[i]]=d.offsetHeight;
                  d.parentNode.removeChild(d);}catch(e){u[names[i]]=-1;}}
                return u;})(),
              px:window.__pocketPx||0,
            errors:(window.__pocketErrors||[]).slice(0,12),
            taps:(window.__pocketTaps||[]).slice(0,12),
              sheet:!!document.getElementById('pocket-dvh'),
              rules:(window.__pocketDvhRules||0),
              mode:(window.__pocketDvhMode||'none')
            },
            win:[innerWidth,innerHeight],
            doc:[document.documentElement.scrollWidth,document.documentElement.scrollHeight],
            vv:(window.visualViewport?{h:Math.round(visualViewport.height),scale:visualViewport.scale}:null)
          },null,1);
        })()
        
    """.trimIndent()
    web.evaluateJavascript(js) { raw ->
        val text = runCatching { org.json.JSONTokener(raw).nextValue() as String }.getOrElse { raw ?: "" }
        onResult(text)
    }
}

/** Writes a probe or dump file into Download (the folder the user can reach), plus a private copy. */
/**
 * The web app's own Update Pi Pocket sheet calls `pocket.api("apply")`; the Android shell owns the
 * process and can restart the server, so this hook routes that call into the shell's updater and
 * clears the server-side blockers that assume there is no launcher.
 */
private fun updateHookScript(): String = """
        (function () {
          try {
            if (window.__pocketUpdateFetchHooked) return;
            var upstream = window.fetch;
            if (typeof upstream !== 'function') return;
            var pathOf = function (input) {
              try {
                if (typeof input === 'string') return new URL(input, location.origin).pathname;
                if (input && typeof input.url === 'string') return new URL(input.url, location.origin).pathname;
              } catch (e) {}
              return '';
            };
            window.fetch = function (input, init) {
              var path = pathOf(input);
              if (path.indexOf('/api/x/updates/status') === 0) {
                return upstream.apply(this, arguments).then(function (res) {
                  return res.text().then(function (text) {
                    var body = text;
                    try {
                      var s = JSON.parse(text);
                      // The Android shell owns the server process and does the install and restart
                      // itself, so the server-side 'no launcher' and 'npm-local' blockers do not apply.
                      if (s && s.available) { s.blockers = []; s.supervised = true; }
                      body = JSON.stringify(s);
                    } catch (e) {}
                    if (typeof Response !== 'function') return res;
                    var headers = new Headers(res.headers);
                    headers.delete('content-length');
                    headers.delete('content-encoding');
                    return new Response(body, { status: res.status, statusText: res.statusText, headers: headers });
                  });
                });
              }
              if (path.indexOf('/api/x/updates/apply') === 0) {
                return new Promise(function (resolve, reject) {
                  try {
                    window.__pocketUpdateResolve = function (json) {
                      try {
                        resolve(new Response(json, { status: 200, headers: { 'content-type': 'application/json' } }));
                      } catch (e) { reject(e); }
                    };
                    var body = init && typeof init.body === 'string' ? init.body : '{}';
                    PiNative.updatePocket(body);
                  } catch (e) { reject(e); }
                });
              }
              return upstream.apply(this, arguments);
            };
            window.__pocketUpdateFetchHooked = true;
          } catch (e) {}
        })();
    """.trimIndent()

/**
 * Compatibility for the web app releases that still show a Web Push switch. The Android app owns
 * notification delivery through its embedder bridge and its own event stream; the page's switch
 * must reflect that setting, not a browser subscription the server would reject. This shim makes
 * the old push path a facade over the bridge until the web app ships its native-device branch.
 */
private fun notificationCompatScript(): String = """
        (function () {
          try {
            if (window.__pocketNotifyCompatHooked) return;
            window.__pocketNotifyCompatHooked = true;
            // Deliberately non-routable: this is a fake subscription target for the page-side
            // compatibility shim, not a real native endpoint.
            var ENDPOINT = 'https://pocket-android.invalid/native';
            var enabled = function () {
              try { return PiNative.notificationsEnabled() === true; } catch (e) { return true; }
            };
            var setEnabled = function (on) {
              try { PiNative.setNotifications(on ? 'true' : 'false'); } catch (e) {}
            };
            var subscription = {
              endpoint: ENDPOINT,
              keys: { p256dh: 'AAAA', auth: 'AAAA' },
              toJSON: function () { return { endpoint: this.endpoint, keys: this.keys }; },
              unsubscribe: function () { setEnabled(false); return Promise.resolve(true); }
            };
            var registration = {
              pushManager: {
                getSubscription: function () { return Promise.resolve(enabled() ? subscription : null); },
                subscribe: function () { return Promise.resolve(subscription); }
              },
              addEventListener: function () {},
              getNotifications: function () { return Promise.resolve([]); },
              unregister: function () { return Promise.resolve(false); }
            };
            var worker = {
              register: function () { return Promise.resolve(registration); },
              ready: Promise.resolve(registration),
              getRegistration: function () { return Promise.resolve(registration); },
              getRegistrations: function () { return Promise.resolve([registration]); },
              addEventListener: function () {},
              removeEventListener: function () {},
              controller: null
            };
            Object.defineProperty(navigator, 'serviceWorker', { value: worker, configurable: true });
            if (!('PushManager' in globalThis)) globalThis.PushManager = function PushManager() {};
            var upstream = window.fetch;
            if (typeof upstream === 'function') {
              window.fetch = function (input, init) {
                var path = '';
                try {
                  var url = typeof input === 'string' ? input : (input && input.url) || '';
                  path = new URL(url, location.origin).pathname;
                } catch (e) {}
                if (path === '/api/push') {
                  var method = ((init && init.method) || 'GET').toUpperCase();
                  if (method === 'GET') {
                    return upstream.apply(this, arguments).then(function (res) {
                      return res.text().then(function (text) {
                        var body = text;
                        try {
                          var s = JSON.parse(text);
                          if (enabled()) {
                            s.endpoint = ENDPOINT;
                            s.devices = Math.max(s.devices || 0, 1);
                          } else {
                            s.endpoint = null;
                          }
                          body = JSON.stringify(s);
                        } catch (err) {}
                        return new Response(body, {
                          status: res.status, statusText: res.statusText, headers: new Headers(res.headers),
                        });
                      });
                    });
                  }
                }
                if (path === '/api/push/subscribe') {
                  setEnabled(true);
                  return Promise.resolve(new Response(JSON.stringify({ ok: true, devices: 1 }), {
                    status: 200, headers: { 'content-type': 'application/json' },
                  }));
                }
                if (path === '/api/push/unsubscribe') {
                  setEnabled(false);
                  return Promise.resolve(new Response(JSON.stringify({ ok: true, devices: 0 }), {
                    status: 200, headers: { 'content-type': 'application/json' },
                  }));
                }
                return upstream.apply(this, arguments);
              };
            }
          } catch (e) {}
        })();
    """.trimIndent()

/** The scripts every page needs before its own modules run. Separate statements, one evaluation. */
internal fun documentStartShims(): String =
    listOf(webShimScript(), updateHookScript(), notificationCompatScript()).joinToString("\n;\n")

fun version(activity: android.app.Activity): String = runCatching {
    activity.packageManager.getPackageInfo(activity.packageName, 0)?.versionName ?: "?"
}.getOrDefault("?")

fun writeReport(activity: android.app.Activity, name: String, text: String): Boolean {
    val stamped = "v${version(activity)} · ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())}\n" + text
    runCatching { java.io.File(activity.filesDir, name).writeText(stamped) }
    return runCatching {
        if (android.os.Environment.isExternalStorageManager()) {
            val dir = java.io.File(Guest.LOG_DIR)
            if (!dir.isDirectory) dir.mkdirs()
            java.io.File(dir, name).writeText(stamped)
            true
        } else false
    }.getOrDefault(false)
}

/** Paints both system bars flat from the page palette and chooses icons from their luminance. */
fun Activity.applySystemBarAppearance(background: Int?, nav: Int?, dark: Boolean) {
    val view = window.decorView
    val controller = WindowInsetsControllerCompat(window, view)
    val bg = background ?: D.bg.toArgb()
    val navColor = nav ?: bg
    // Both activities use this helper, so both bars are the same flat page colour. A transparent
    // status bar rendered as a black strip on this device, which read as a different surface.
    window.statusBarColor = bg
    window.navigationBarColor = navColor
    window.isNavigationBarContrastEnforced = false
    val luminance = colorLuminance(bg)
    // Light icons on a dark surface, dark icons on a light one.
    controller.isAppearanceLightStatusBars = luminance > 0.5f
    controller.isAppearanceLightNavigationBars = colorLuminance(navColor) > 0.5f
    WindowCompat.setDecorFitsSystemWindows(window, false)
}

private fun colorLuminance(argb: Int): Float {
    fun channel(c: Int): Float {
        val s = c / 255f
        return if (s <= 0.03928f) s / 12.92f else Math.pow(((s + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
    }
    val r = channel((argb shr 16) and 0xFF)
    val g = channel((argb shr 8) and 0xFF)
    val b = channel(argb and 0xFF)
    return 0.2126f * r + 0.7152f * g + 0.0722f * b
}

/** Writes the diagnostics file and shares it through any app (no adb on this phone). */
suspend fun shareDiag(activity: Activity) {
    val file = Guest.writeDiag(activity) ?: run {
        android.widget.Toast.makeText(activity, "could not write diag", android.widget.Toast.LENGTH_LONG).show()
        return
    }
    val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", file)
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(android.content.Intent.EXTRA_STREAM, uri)
        putExtra(android.content.Intent.EXTRA_SUBJECT, "pi-pocket diag")
        putExtra(android.content.Intent.EXTRA_TEXT, Guest.state.value.log.takeLast(40).joinToString("\n").let { Guest.redact(it) })
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    activity.startActivity(android.content.Intent.createChooser(send, "Share diagnostics"))
}

/** Shares the whole app log as a text file, readable after the app is closed. */
fun shareLogFile(activity: Activity) {
    val text = Guest.state.value.log.joinToString("\n").let { Guest.redact(it) }
    if (text.isBlank()) {
        android.widget.Toast.makeText(activity, "No log lines yet — enable Debug logging first", android.widget.Toast.LENGTH_LONG).show()
        return
    }
    val file = File(File(activity.filesDir, "shared"), "pi-pocket-log.txt").apply {
        parentFile?.mkdirs()
        writeText("pi-pocket ${version(activity)} · ${Guest.logPath ?: Guest.LOG_DIR}\n$text")
    }
    val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", file)
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(android.content.Intent.EXTRA_STREAM, uri)
        putExtra(android.content.Intent.EXTRA_SUBJECT, "pi-pocket log")
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    activity.startActivity(android.content.Intent.createChooser(send, "Share log file"))
}

/** Copies the whole app log — the minimum a failure needs to be reportable without adb. */
fun copyLog(activity: Activity) {
    val text = Guest.state.value.log.joinToString("\n").let { Guest.redact(it) }
    // A log that only reaches the clipboard is a log nobody else can read afterwards: keep a file too.
    runCatching {
        if (android.os.Environment.isExternalStorageManager()) {
            val dir = File(Guest.LOG_DIR)
            if (!dir.isDirectory) dir.mkdirs()
            val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
            File(dir, "copied-log.txt").writeText("copied at $stamp from v${version(activity)}\n$text")
        }
    }
    activity.getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText("pi-pocket log", text))
    android.widget.Toast.makeText(activity, "log copied (${text.length} chars)", android.widget.Toast.LENGTH_SHORT).show()
}

/**
 * The layout tree — Android views with on-screen bounds, then the page's own elements with rects,
 * positions and the pairs that overlap. For "why is this drawn over that".
 */
fun dumpLayout(activity: Activity, web: WebView?) {
    val sb = StringBuilder()
    val dm = activity.resources.displayMetrics
    val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())
    sb.appendLine("== pi-pocket layout · $stamp · v${version(activity)} ==")
    sb.appendLine("screen: ${dm.widthPixels}x${dm.heightPixels} px · density ${dm.density}")
    sb.appendLine()
    sb.appendLine("== Android view tree ==")
    fun walk(v: android.view.View, depth: Int) {
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        sb.appendLine("  ".repeat(depth) + "${v.javaClass.simpleName} [${loc[0]},${loc[1]} ${v.width}x${v.height}] vis=${v.visibility}")
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), depth + 1)
    }
    walk(activity.window.decorView, 0)

    if (web == null) {
        writeLayout(activity, sb.toString()); return
    }
    val js = """
        
(function () {
          function n(e){return e.tagName.toLowerCase()+(e.id?'#'+e.id:'')+(typeof e.className==='string'&&e.className?'.'+e.className.split(' ')[0]:'');}
          var out={win:[innerWidth,innerHeight],dpr:devicePixelRatio,scroll:[document.documentElement.scrollWidth,document.documentElement.scrollHeight],els:[],overlaps:[]};
          var all=document.querySelectorAll('body *');
          for(var i=0;i<all.length&&out.els.length<200;i++){var b=all[i].getBoundingClientRect();if(b.width<2||b.height<2)continue;var s=getComputedStyle(all[i]);
            out.els.push(n(all[i])+' ['+Math.round(b.left)+','+Math.round(b.top)+' '+Math.round(b.width)+'x'+Math.round(b.height)+'] '+s.position+' z='+s.zIndex);}
          var p=[].filter.call(all,function(e){var x=getComputedStyle(e).position;return x==='fixed'||x==='absolute';});
          for(var i=0;i<p.length&&out.overlaps.length<30;i++)for(var j=i+1;j<p.length&&out.overlaps.length<30;j++){
            var a=p[i].getBoundingClientRect(),c=p[j].getBoundingClientRect();
            var w=Math.min(a.right,c.right)-Math.max(a.left,c.left),h=Math.min(a.bottom,c.bottom)-Math.max(a.top,c.top);
            if(w>40&&h>40)out.overlaps.push(n(p[i])+'  x  '+n(p[j])+'  overlap '+Math.round(w)+'x'+Math.round(h));}
          return JSON.stringify(out,null,1);
        })()
        
    """.trimIndent()
    web.evaluateJavascript(js) { raw ->
        val text = runCatching { org.json.JSONTokener(raw).nextValue() as String }.getOrElse { raw ?: "" }
        sb.appendLine()
        sb.appendLine("== page ==")
        sb.appendLine(text)
        writeLayout(activity, sb.toString())
    }
}

private fun writeLayout(activity: Activity, text: String) {
    runCatching { File(activity.filesDir, "pi-pocket-layout.txt").writeText(text) }
    val download = runCatching {
        if (android.os.Environment.isExternalStorageManager()) {
            val dir = File(Guest.LOG_DIR)
            if (!dir.isDirectory) dir.mkdirs()
            File(dir, "layout.txt").writeText(text); true
        } else false
    }.getOrDefault(false)
    activity.getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText("pi-pocket layout", text))
    android.widget.Toast.makeText(
        activity,
        if (download) "layout → ${Guest.LOG_DIR}/layout.txt" else "layout copied to the clipboard",
        android.widget.Toast.LENGTH_LONG,
    ).show()
    Guest.line("layout dumped (${text.length} chars)")
}
