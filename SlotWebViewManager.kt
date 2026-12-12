package com.controller.multimessenger

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.*
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import java.io.ByteArrayInputStream

class SlotWebViewManager(
    private val context: Context,
    private val slotIndex: Int,
    private val webView: WebView,
    private val onStatusChanged: (slot: Int, status: String) -> Unit
) {
    private var isDesktopMode = true
    private var isFastModeEnabled = true
    private var boostGain = 1f

    /** true হলে এই স্লটের কুকি/লগইন সত্যিই আলাদা প্রোফাইলে আছে */
    val isIsolated: Boolean

    var isInCall = false
        private set

    companion object {
        const val MESSENGER_URL = "https://www.messenger.com/"
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

        // মেসেঞ্জারের UI বদলালে শুধু এই লিস্টগুলো এডিট করলেই হবে (সব ছোট হাতের অক্ষরে)
        val JOIN_EXACT = listOf("join")
        val JOIN_CONTAINS = listOf("join call", "join audio", "join voice", "কলে যোগ দিন")
        val CALL_CONTAINS = listOf("start a voice call", "audio call", "voice call", "অডিও কল")
        val END_CONTAINS = listOf("leave call", "end call", "hang up", "কল কাটুন", "কল ত্যাগ করুন")

        private val ALLOWED_HOSTS = listOf("messenger.com", "facebook.com")
    }

    init {
        isIsolated = applyIsolatedProfile()
        configureWebView()
    }

    /**
     * আগের কোডে WebView.setDataDirectorySuffix ব্যবহার হয়েছিল। সেটা প্রসেসে একবারই কাজ করে
     * এবং WebView তৈরির আগে কল করতে হয়, তাই ৫টি স্লট আসলে একই কুকি শেয়ার করছিল।
     * এখন প্রতি স্লটে আলাদা Profile (androidx.webkit) ব্যবহার হচ্ছে।
     */
    private fun applyIsolatedProfile(): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return false
        return try {
            val name = "slot_$slotIndex"
            ProfileStore.getInstance().getOrCreateProfile(name)
            WebViewCompat.setProfile(webView, name)
            true
        } catch (_: Exception) {
            false
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.userAgentString = if (isDesktopMode) DESKTOP_UA else MOBILE_UA
        settings.allowFileAccess = false
        settings.allowContentAccess = false

        webView.setInitialScale(62)

        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                // শুধু মেসেঞ্জার/ফেসবুক ডোমেইনকে মাইক-ক্যামেরা অনুমতি দেওয়া হবে
                val host = request.origin?.host ?: ""
                val allowed = ALLOWED_HOSTS.any { host == it || host.endsWith(".$it") }
                if (allowed) request.grant(request.resources) else request.deny()
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                if (isFastModeEnabled && request != null && !request.isForMainFrame) {
                    val url = request.url.toString().lowercase()
                    if (url.endsWith(".mp4") || url.endsWith(".gif") ||
                        url.contains("analytics")
                    ) {
                        // null স্ট্রিম কিছু ডিভাইসে ক্র্যাশ করে, তাই খালি স্ট্রিম
                        return WebResourceResponse(
                            "text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0))
                        )
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!isInCall) onStatusChanged(slotIndex, "READY")
                if (boostGain > 1f) injectBoost()
            }
        }
    }

    fun loadMessenger() {
        onStatusChanged(slotIndex, "LOADING...")
        webView.loadUrl(MESSENGER_URL)
    }

    fun reload() {
        isInCall = false
        webView.reload()
    }

    fun toggleDesktopMode(): Boolean {
        isDesktopMode = !isDesktopMode
        webView.settings.userAgentString = if (isDesktopMode) DESKTOP_UA else MOBILE_UA
        reload()
        return isDesktopMode
    }

    private fun jsArray(list: List<String>) = JSONArray(list).toString()

    fun triggerJoinOrStartCall() {
        onStatusChanged(slotIndex, "CALLING")
        val js = """
            (function(joinExact, joinContains, callContains) {
                function visible(el) { return el.getClientRects().length > 0; }
                var els = Array.prototype.slice.call(
                    document.querySelectorAll('[role="button"], button, a')).filter(visible);
                function texts(el) {
                    return [(el.getAttribute('aria-label') || ''), (el.innerText || '')]
                        .map(function(t) { return t.trim().toLowerCase(); });
                }
                function find(exact, contains) {
                    return els.find(function(el) {
                        return texts(el).some(function(t) {
                            return t && (exact.indexOf(t) >= 0 ||
                                contains.some(function(c) { return t.indexOf(c) >= 0; }));
                        });
                    });
                }
                var joinBtn = find(joinExact, joinContains);
                if (joinBtn) { joinBtn.click(); return 'JOINED_ACTIVE_CALL'; }
                var callBtn = find([], callContains);
                if (callBtn) { callBtn.click(); return 'STARTED_NEW_CALL'; }
                return 'NO_CALL_BUTTON_FOUND';
            })(JOIN_EXACT, JOIN_CONTAINS, CALL_CONTAINS);
        """.trimIndent()
            .replace("JOIN_EXACT", jsArray(JOIN_EXACT))
            .replace("JOIN_CONTAINS", jsArray(JOIN_CONTAINS))
            .replace("CALL_CONTAINS", jsArray(CALL_CONTAINS))

        webView.evaluateJavascript(js) { result ->
            val clean = result?.trim('"') ?: ""
            // আগের কোডে contains("CALL") ছিল, যা 'NO_CALL_BUTTON_FOUND'-এও মিলে যেত
            val ok = clean == "JOINED_ACTIVE_CALL" || clean == "STARTED_NEW_CALL"
            isInCall = ok
            onStatusChanged(slotIndex, if (ok) "IN CALL" else "NO TARGET")
        }
    }

    fun triggerEndCall() {
        val js = """
            (function(endContains) {
                var els = Array.prototype.slice.call(
                    document.querySelectorAll('[role="button"], button'))
                    .filter(function(el) { return el.getClientRects().length > 0; });
                var btn = els.find(function(el) {
                    var t = ((el.getAttribute('aria-label') || '') + ' ' + (el.innerText || '')).toLowerCase();
                    return endContains.some(function(c) { return t.indexOf(c) >= 0; });
                });
                if (btn) { btn.click(); return 'ENDED'; }
                return 'NOT_IN_CALL';
            })(END_CONTAINS);
        """.trimIndent().replace("END_CONTAINS", jsArray(END_CONTAINS))

        webView.evaluateJavascript(js) { result ->
            val ended = result?.trim('"') == "ENDED"
            isInCall = false
            onStatusChanged(slotIndex, if (ended) "ENDED" else "NOT IN CALL")
        }
    }

    /**
     * সফটওয়্যার ভলিউম বুস্ট (Web Audio GainNode)। gain = 1 মানে বন্ধ।
     * এটা best-effort: পেজের <audio>/<video> এলিমেন্টকে গেইন নোডের মধ্য দিয়ে পাঠায়।
     */
    fun setBoost(gain: Float) {
        boostGain = gain
        injectBoost()
    }

    private fun injectBoost() {
        val js = """
            (function(G) {
                window.__mmGain = G;
                if (window.__mmInstalled) { if (window.__mmApply) window.__mmApply(); return 'UPDATED'; }
                if (G <= 1) return 'OFF';
                var Ctx = window.AudioContext || window.webkitAudioContext;
                if (!Ctx) return 'NO_AUDIOCONTEXT';
                window.__mmInstalled = true;
                var ctx = new Ctx();
                var gains = [];
                var hooked = new WeakSet();
                function level() { return window.__mmGain || 1; }
                function applyAll() {
                    gains.forEach(function(n) { n.gain.value = level(); });
                    document.querySelectorAll('audio,video').forEach(function(m) {
                        try { m.muted = false; m.volume = 1; } catch (e) {}
                    });
                }
                window.__mmApply = applyAll;
                function hook(el) {
                    if (hooked.has(el)) return;
                    hooked.add(el);
                    try {
                        var src = ctx.createMediaElementSource(el);
                        var g = ctx.createGain();
                        g.gain.value = level();
                        var lim = ctx.createDynamicsCompressor();
                        lim.threshold.value = -6; lim.knee.value = 0; lim.ratio.value = 20;
                        lim.attack.value = 0.003; lim.release.value = 0.1;
                        src.connect(g); g.connect(lim); lim.connect(ctx.destination);
                        gains.push(g);
                    } catch (e) {}
                }
                function scan() { document.querySelectorAll('audio,video').forEach(hook); }
                ctx.resume().then(function() {
                    // কনটেক্সট না চললে হুক করলে অডিও নীরব হয়ে যায়, তাই শুধু running হলে হুক
                    if (ctx.state === 'running') {
                        scan();
                        new MutationObserver(scan).observe(document.documentElement, {childList: true, subtree: true});
                        applyAll();
                    }
                });
                return 'INSTALLED';
            })(GAIN_VALUE);
        """.trimIndent().replace("GAIN_VALUE", boostGain.toString())
        webView.evaluateJavascript(js, null)
    }

    fun clearCacheLight() {
        webView.clearCache(false)
    }
}
