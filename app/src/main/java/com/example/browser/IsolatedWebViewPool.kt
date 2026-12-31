package com.example.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Build
import android.os.Message
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.example.data.local.BrowserTabEntity
import com.example.domain.DomainLockPolicy
import org.json.JSONObject

data class WebTabCallbacks(
    val onPageStarted: (tabId: String, url: String) -> Unit,
    val onPageFinished: (tabId: String, url: String, canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    val onProgressChanged: (tabId: String, progress: Int) -> Unit,
    val onDomainBlocked: (blockedUrl: String) -> Unit,
    val onRendererCrashed: (tabId: String) -> Unit,
)

enum class FillEmailResult {
    FILLED,
    NOT_FOUND,
    BLOCKED_ORIGIN,
}

data class TabProfileStats(
    val profileName: String,
    val isMultiProfile: Boolean,
    val isLoadedInRam: Boolean,
    val hasCookies: Boolean,
    val viewportPreset: String,
    val lastWipedAt: Long?,
)

/**
 * Manages one live, fully isolated WebView instance per browser tab.
 * Uses AndroidX WebKit Multi-Profile (ProfileStore + WebViewCompat.setProfile) so each tab
 * gets its own isolated cookies, localStorage, sessionStorage, IndexedDB, cache, and service workers.
 */
class IsolatedWebViewPool(
    private val context: Context,
    private val callbacks: WebTabCallbacks,
) {
    private val webViews = mutableMapOf<String, CaptchaFriendlyWebView>()
    private val viewportModes = mutableMapOf<String, String>()
    private val defaultUserAgents = mutableMapOf<String, String>()
    private val captchaFocusModes = mutableMapOf<String, Boolean>()

    val isMultiProfileSupported: Boolean =
        runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }
            .getOrDefault(false)

    private val profileStore: ProfileStore? =
        if (isMultiProfileSupported) {
            runCatching { ProfileStore.getInstance() }.getOrNull()
        } else {
            null
        }

    fun getOrCreateWebView(tab: BrowserTabEntity, darkTheme: Boolean): WebView {
        webViews[tab.id]?.let { existing ->
            // Keep original un-inverted colors while the user is solving CAPTCHA in Focus Stage
            if (captchaFocusModes[tab.id] != true) {
                applyDarkMode(existing, darkTheme)
            }
            applyViewportPresetIfChanged(tab.id, existing, tab.viewportPreset)
            return existing
        }

        val webView = createIsolatedWebView(tab, darkTheme)
        webViews[tab.id] = webView
        viewportModes[tab.id] = tab.viewportPreset

        val targetUrl = tab.lastKnownUrl.takeIf { DomainLockPolicy.isAllowedNavigation(it) }
            ?: DomainLockPolicy.HOME_URL
        webView.loadUrl(targetUrl)
        return webView
    }

    fun getExistingWebView(tabId: String): WebView? = webViews[tabId]

    fun goHome(tabId: String) {
        webViews[tabId]?.loadUrl(DomainLockPolicy.HOME_URL)
    }

    fun reload(tabId: String) {
        webViews[tabId]?.reload()
    }

    fun goBack(tabId: String) {
        val wv = webViews[tabId] ?: return
        if (wv.canGoBack()) {
            wv.goBack()
        }
    }

    fun goForward(tabId: String) {
        val wv = webViews[tabId] ?: return
        if (wv.canGoForward()) {
            wv.goForward()
        }
    }

    fun applyDesktopMode(tabId: String, enabled: Boolean) {
        val preset = if (enabled) BrowserTabEntity.VIEWPORT_DESKTOP else BrowserTabEntity.VIEWPORT_MOBILE
        applyViewportPreset(tabId, preset)
    }

    fun applyViewportPreset(tabId: String, preset: String) {
        val wv = webViews[tabId] ?: return
        applyViewportPresetIfChanged(tabId, wv, preset)
        wv.reload()
    }

    fun loadedWebViewIds(): Set<String> = webViews.keys.toSet()

    fun inspectProfileStats(tab: BrowserTabEntity): TabProfileStats {
        val store = profileStore
        val cm = if (isMultiProfileSupported && store != null) {
            runCatching { store.getProfile(tab.profileName)?.cookieManager }.getOrNull()
        } else {
            runCatching { CookieManager.getInstance() }.getOrNull()
        }
        val cookieStr = runCatching { cm?.getCookie(DomainLockPolicy.HOME_URL) }.getOrNull()
        return TabProfileStats(
            profileName = tab.profileName,
            isMultiProfile = isMultiProfileSupported,
            isLoadedInRam = webViews.containsKey(tab.id),
            hasCookies = !cookieStr.isNullOrBlank(),
            viewportPreset = tab.viewportPreset,
            lastWipedAt = tab.lastWipedAt,
        )
    }

    fun clearTabCookiesOnly(tab: BrowserTabEntity) {
        val store = profileStore
        val cm = if (isMultiProfileSupported && store != null) {
            runCatching { store.getProfile(tab.profileName)?.cookieManager }.getOrNull()
        } else {
            runCatching { CookieManager.getInstance() }.getOrNull()
        }
        runCatching {
            cm?.removeAllCookies(null)
            cm?.flush()
        }
        webViews[tab.id]?.reload()
    }

    fun clearTabCacheAndStorage(tab: BrowserTabEntity, darkTheme: Boolean): WebView {
        webViews[tab.id]?.let { existing ->
            runCatching { existing.clearCache(true) }
            runCatching { existing.clearFormData() }
            runCatching { existing.clearHistory() }
        }
        val store = profileStore
        runCatching {
            if (isMultiProfileSupported && store != null) {
                store.getProfile(tab.profileName)?.webStorage?.deleteAllData()
            } else {
                android.webkit.WebStorage.getInstance().deleteAllData()
            }
        }
        return resetTabProfile(tab, darkTheme)
    }

    /**
     * Releases live WebView instances from RAM for idle background tabs while keeping their
     * isolated Chromium profiles (cookies/storage) intact on disk.
     */
    fun unloadIdleWebViews(keepIds: Set<String>): Int {
        val toUnload = webViews.keys.filterNot { it in keepIds }
        toUnload.forEach { destroyTabWebView(it) }
        return toUnload.size
    }

    /**
     * Optimizes the live WebView for smooth, accurate human CAPTCHA interaction when hoisted into
     * CaptchaFocusStage, adapting controls per detected CAPTCHA type:
     * - Original un-inverted colors for ALL types so puzzle gaps/images keep true contrast
     * - SLIDER / ROTATE / CHECKBOX: strict drag-lock, no overscroll bounce, no zoom, no long-press
     * - IMAGE_GRID: anti-overscroll + original colors, pinch-zoom allowed for tiny image tiles
     * - TEXT_INPUT: natural keyboard, selection, and paste without blocking touch events
     */
    fun isUserInteracting(tabId: String): Boolean = webViews[tabId]?.isUserInteracting == true

    fun lastTouchAtMs(tabId: String): Long = webViews[tabId]?.lastTouchAtMs ?: 0L

    fun setCaptchaFocusMode(
        tabId: String,
        enabled: Boolean,
        systemDarkTheme: Boolean,
        captchaKind: CaptchaKind = CaptchaKind.SLIDER,
    ) {
        captchaFocusModes[tabId] = enabled
        val wv = webViews[tabId] ?: return
        wv.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        if (enabled) {
            // Always preserve original site colors during CAPTCHA solving
            applyDarkMode(wv, false)
            wv.settings.textZoom = 100
            wv.onResume()
            when (captchaKind) {
                CaptchaKind.TEXT_INPUT -> {
                    wv.lockTouchForCaptcha = false
                    wv.overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                    wv.isLongClickable = true
                    wv.setOnLongClickListener(null)
                    wv.isHapticFeedbackEnabled = true
                    wv.isHorizontalScrollBarEnabled = true
                    wv.settings.setSupportZoom(true)
                    wv.settings.builtInZoomControls = true
                }
                CaptchaKind.IMAGE_GRID -> {
                    wv.lockTouchForCaptcha = true
                    wv.overScrollMode = View.OVER_SCROLL_NEVER
                    wv.isLongClickable = false
                    wv.setOnLongClickListener { true }
                    wv.isHapticFeedbackEnabled = true
                    wv.isHorizontalScrollBarEnabled = false
                    wv.settings.setSupportZoom(true)
                    wv.settings.builtInZoomControls = true
                }
                else -> {
                    wv.lockTouchForCaptcha = true
                    wv.overScrollMode = View.OVER_SCROLL_NEVER
                    wv.isLongClickable = false
                    wv.setOnLongClickListener { true }
                    wv.isHapticFeedbackEnabled = false
                    wv.isHorizontalScrollBarEnabled = false
                    wv.settings.setSupportZoom(false)
                    wv.settings.builtInZoomControls = false
                    var guard = 0
                    while (guard < 8 && wv.zoomOut()) {
                        guard++
                    }
                }
            }
        } else {
            wv.lockTouchForCaptcha = false
            wv.isUserInteracting = false
            wv.overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            wv.isLongClickable = true
            wv.setOnLongClickListener(null)
            wv.isHapticFeedbackEnabled = true
            wv.isHorizontalScrollBarEnabled = true
            wv.settings.setSupportZoom(true)
            wv.settings.builtInZoomControls = true
            applyDarkMode(wv, systemDarkTheme)
            // Always restore the original full page DOM styling when leaving CAPTCHA focus stage
            VmosAuthAutomationScript.isolateCaptchaOnly(wv, enabled = false) {}
        }
    }

    fun resetTabProfile(tab: BrowserTabEntity, darkTheme: Boolean): WebView {
        destroyTabWebView(tab.id)
        deleteProfileStorage(tab.profileName)
        return getOrCreateWebView(tab.copy(lastKnownUrl = DomainLockPolicy.HOME_URL), darkTheme)
    }

    fun clearTabWebOnly(tab: BrowserTabEntity, darkTheme: Boolean): WebView {
        return resetTabProfile(tab, darkTheme)
    }

    fun destroyAndDeleteTab(tab: BrowserTabEntity) {
        destroyTabWebView(tab.id)
        deleteProfileStorage(tab.profileName)
    }

    fun destroyAllWithoutDeletingData() {
        val ids = webViews.keys.toList()
        ids.forEach { destroyTabWebView(it) }
    }

    fun fillEmailIntoActiveForm(
        tabId: String,
        email: String,
        onResult: (FillEmailResult) -> Unit,
    ) {
        val webView = webViews[tabId]
        if (webView == null) {
            onResult(FillEmailResult.NOT_FOUND)
            return
        }
        val currentUrl = webView.url
        if (!DomainLockPolicy.isVmosOrigin(currentUrl)) {
            onResult(FillEmailResult.BLOCKED_ORIGIN)
            return
        }

        val escapedEmail = JSONObject.quote(email)
        val js = """
            (function() {
              function isVisible(el) {
                if (!el || el.disabled || el.readOnly) return false;
                var rect = el.getBoundingClientRect();
                var style = window.getComputedStyle(el);
                return rect.width > 0 && rect.height > 0 && style.visibility !== 'hidden' && style.display !== 'none';
              }
              function setNativeValue(el, value) {
                var proto = window.HTMLInputElement.prototype;
                var setter = Object.getOwnPropertyDescriptor(proto, 'value').set;
                if (setter) {
                  setter.call(el, value);
                } else {
                  el.value = value;
                }
                el.dispatchEvent(new Event('input', { bubbles: true }));
                el.dispatchEvent(new Event('change', { bubbles: true }));
                el.dispatchEvent(new Event('blur', { bubbles: true }));
              }
              var valueToFill = $escapedEmail;
              var active = document.activeElement;
              if (active && active.tagName === 'INPUT') {
                var t = (active.type || 'text').toLowerCase();
                if (t === 'email' || t === 'text' || t === 'search' || t === 'tel') {
                  if (isVisible(active)) {
                    setNativeValue(active, valueToFill);
                    return 'FILLED';
                  }
                }
              }
              var inputs = Array.from(document.querySelectorAll('input'));
              var target = inputs.find(function(el) {
                return (el.type || '').toLowerCase() === 'email' && isVisible(el);
              });
              if (!target) {
                target = inputs.find(function(el) {
                  if (!isVisible(el)) return false;
                  var t = (el.type || 'text').toLowerCase();
                  if (t === 'password' || t === 'hidden' || t === 'checkbox' || t === 'radio' || t === 'submit') return false;
                  var hint = [el.name, el.id, el.placeholder, el.getAttribute('aria-label'), el.autocomplete]
                    .filter(Boolean)
                    .join(' ')
                    .toLowerCase();
                  return hint.indexOf('mail') !== -1 || hint.indexOf('account') !== -1 || hint.indexOf('user') !== -1 || hint.indexOf('tài khoản') !== -1;
                });
              }
              if (!target) {
                target = inputs.find(function(el) {
                  if (!isVisible(el)) return false;
                  var t = (el.type || 'text').toLowerCase();
                  return t === 'text';
                });
              }
              if (target) {
                target.focus();
                setNativeValue(target, valueToFill);
                return 'FILLED';
              }
              return 'NOT_FOUND';
            })();
        """.trimIndent()

        webView.evaluateJavascript(js) { rawResult ->
            val cleaned = rawResult?.trim('"')
            if (cleaned == "FILLED") {
                onResult(FillEmailResult.FILLED)
            } else {
                onResult(FillEmailResult.NOT_FOUND)
            }
        }
    }

    private fun destroyTabWebView(tabId: String) {
        val wv = webViews.remove(tabId) ?: return
        viewportModes.remove(tabId)
        defaultUserAgents.remove(tabId)
        captchaFocusModes.remove(tabId)
        runCatching {
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.stopLoading()
            wv.webChromeClient = null
            wv.webViewClient = WebViewClient()
            wv.loadUrl("about:blank")
            wv.clearHistory()
            wv.removeAllViews()
            wv.destroy()
        }
    }

    private fun deleteProfileStorage(profileName: String) {
        val store = profileStore
        if (isMultiProfileSupported && store != null) {
            runCatching {
                if (store.getProfile(profileName) != null) {
                    store.deleteProfile(profileName)
                }
            }
        } else {
            runCatching {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createIsolatedWebView(tab: BrowserTabEntity, darkTheme: Boolean): CaptchaFriendlyWebView {
        val webView = CaptchaFriendlyWebView(context).apply {
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            isFocusable = true
            isFocusableInTouchMode = true
        }

        // Bind dedicated Chromium profile BEFORE loading any URL
        val store = profileStore
        val activeProfile: Profile? = if (isMultiProfileSupported && store != null) {
            runCatching {
                val profile = store.getOrCreateProfile(tab.profileName)
                WebViewCompat.setProfile(webView, tab.profileName)
                profile
            }.getOrNull()
        } else {
            null
        }

        val profileCookieManager = activeProfile?.cookieManager ?: CookieManager.getInstance()
        profileCookieManager.setAcceptCookie(true)
        profileCookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            loadsImagesAutomatically = true
            useWideViewPort = true
            loadWithOverviewMode = true
            textZoom = 100
            mediaPlaybackRequiresUserGesture = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                offscreenPreRaster = false
            }
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            // Hardening: block local file/content access and mixed HTTP content
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeBrowsingEnabled = true
            }
            defaultUserAgents[tab.id] = userAgentString
            userAgentString = resolveUserAgent(tab.viewportPreset, userAgentString)
        }

        applyDarkMode(webView, darkTheme)

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean {
                val url = request?.url?.toString() ?: return true
                // Only strictly enforce lock on main frame navigations
                if (request.isForMainFrame && !DomainLockPolicy.isAllowedNavigation(url)) {
                    callbacks.onDomainBlocked(url)
                    return true
                }
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (!url.isNullOrBlank() && DomainLockPolicy.isAllowedNavigation(url)) {
                    callbacks.onPageStarted(tab.id, url)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val safeUrl = url?.takeIf { DomainLockPolicy.isAllowedNavigation(it) }
                    ?: DomainLockPolicy.HOME_URL
                callbacks.onPageFinished(
                    tab.id,
                    safeUrl,
                    view?.canGoBack() == true,
                    view?.canGoForward() == true,
                )
                profileCookieManager.flush()
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?,
            ) {
                // Strictly reject invalid SSL certificates
                handler?.cancel()
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?,
            ): Boolean {
                destroyTabWebView(tab.id)
                callbacks.onRendererCrashed(tab.id)
                return true
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                callbacks.onProgressChanged(tab.id, newProgress.coerceIn(0, 100))
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?,
            ): Boolean {
                val hitResult = view?.hitTestResult
                val targetUrl = hitResult?.extra
                if (!targetUrl.isNullOrBlank()) {
                    if (DomainLockPolicy.isAllowedNavigation(targetUrl)) {
                        view.loadUrl(targetUrl)
                    } else {
                        callbacks.onDomainBlocked(targetUrl)
                    }
                    return false
                }

                // For JS window.open(...) popups (e.g. Google/Facebook OAuth) intercept target URL safely
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                val tempWebView = WebView(context).apply {
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            popupView: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val popupUrl = request?.url?.toString()
                            if (DomainLockPolicy.isAllowedNavigation(popupUrl)) {
                                view?.loadUrl(popupUrl!!)
                            } else if (!popupUrl.isNullOrBlank()) {
                                callbacks.onDomainBlocked(popupUrl)
                            }
                            popupView?.stopLoading()
                            popupView?.post { popupView.destroy() }
                            return true
                        }
                    }
                }
                transport.webView = tempWebView
                resultMsg.sendToTarget()
                return true
            }
        }

        return webView
    }

    private fun applyViewportPresetIfChanged(tabId: String, webView: WebView, preset: String) {
        val prev = viewportModes[tabId]
        if (prev == preset) return
        viewportModes[tabId] = preset
        val baseUa = defaultUserAgents[tabId] ?: webView.settings.userAgentString
        webView.settings.userAgentString = resolveUserAgent(preset, baseUa)
    }

    private fun resolveUserAgent(preset: String, baseUa: String): String = when (preset) {
        BrowserTabEntity.VIEWPORT_DESKTOP -> DESKTOP_USER_AGENT
        BrowserTabEntity.VIEWPORT_TABLET -> TABLET_USER_AGENT
        else -> baseUa
    }

    private fun applyDarkMode(webView: WebView, darkTheme: Boolean) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            runCatching {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, darkTheme)
            }
        }
    }

    companion object {
        private const val TABLET_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; Tablet) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}

/**
 * Custom WebView tuned for uninterrupted manual slider/puzzle CAPTCHA dragging inside
 * Jetpack Compose containers. Prevents parent scroll/gesture layers from stealing
 * ACTION_MOVE events and keeps coordinates steady without overscroll bounce.
 */
class CaptchaFriendlyWebView(context: Context) : WebView(context) {
    var lockTouchForCaptcha: Boolean = false
    @Volatile
    var isUserInteracting: Boolean = false
    @Volatile
    var lastTouchAtMs: Long = 0L

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        if (ev != null) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN,
                MotionEvent.ACTION_MOVE,
                MotionEvent.ACTION_POINTER_DOWN -> {
                    isUserInteracting = true
                    lastTouchAtMs = System.currentTimeMillis()
                }
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    isUserInteracting = false
                    lastTouchAtMs = System.currentTimeMillis()
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent?): Boolean {
        if (lockTouchForCaptcha && event != null) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN,
                MotionEvent.ACTION_MOVE,
                MotionEvent.ACTION_POINTER_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onOverScrolled(scrollX: Int, scrollY: Int, clampedX: Boolean, clampedY: Boolean) {
        if (lockTouchForCaptcha) {
            return
        }
        super.onOverScrolled(scrollX, scrollY, clampedX, clampedY)
    }
}
