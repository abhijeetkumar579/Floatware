package com.example.floatingbrowser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Point
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.graphics.drawable.RippleDrawable
import android.net.http.SslError
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.service.quicksettings.TileService
import android.text.InputType
import android.text.TextUtils
import android.util.DisplayMetrics
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlin.math.max
import kotlin.math.min

private val C_SURFACE = 0xFF14171C.toInt()
private val C_BAR = 0xFF1B1F27.toInt()
private val C_FIELD = 0xFF0F1216.toInt()
private val C_STROKE = 0xFF2A2F3A.toInt()
private val C_MENU = 0xFF232834.toInt()
private val C_TEXT = 0xFFE8EAED.toInt()
private val C_HINT = 0xFF8A93A0.toInt()
private val C_ICON = 0xFFC9CED6.toInt()
private val C_ACCENT = 0xFF5B8CFF.toInt()

/**
 * Foreground service that owns the floating browser window.
 * The window exists only while the service runs: close it and everything disappears.
 */
class FloatingBrowserService : Service() {

    companion object {
        const val ACTION_SHOW = "com.example.floatingbrowser.action.SHOW"
        const val ACTION_CLOSE = "com.example.floatingbrowser.action.CLOSE"
        const val EXTRA_URL = "extra_url"
        private const val CHANNEL_ID = "floating_browser"
        private const val NOTIFICATION_ID = 1001
        private const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/124.0.0.0 Safari/537.36"

        @Volatile
        var isRunning = false

        fun showIntent(context: Context, url: String?): Intent =
            Intent(context, FloatingBrowserService::class.java).apply {
                action = ACTION_SHOW
                if (url != null) putExtra(EXTRA_URL, url)
            }
    }

    private lateinit var wm: WindowManager
    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())

    private var root: FrameLayout? = null
    private var column: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var webView: WebView? = null
    private var urlBar: EditText? = null
    private var progressBar: ProgressBar? = null
    private var backBtn: ImageButton? = null
    private var forwardBtn: ImageButton? = null
    private var starBtn: ImageButton? = null
    private var menuPanel: LinearLayout? = null
    private var desktopSwitch: Switch? = null

    private var currentTitle: String = ""
    private var currentFavicon: Bitmap? = null
    private var mobileUa: String = ""
    private var appliedDesktop: Boolean? = null
    private var closing = false

    private val minW get() = dp(280)
    private val minH get() = dp(260)

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == Prefs.KEY_DESKTOP) {
            handler.post {
                val on = prefs.desktopMode
                desktopSwitch?.isChecked = on
                applyDesktopMode(on, reload = true)
            }
        }
    }

    // ------------------------------------------------------------------ lifecycle

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        prefs = Prefs(this)
        prefs.registerListener(prefListener)
        requestTileRefresh()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CLOSE) {
            closeBrowser()
            return START_NOT_STICKY
        }

        startAsForeground()

        if (!Settings.canDrawOverlays(this)) {
            toast("Allow \"Display over other apps\" first")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val url = intent?.getStringExtra(EXTRA_URL)
        if (root == null) {
            createWindow(url)
        } else {
            closing = false
            bringToFront()
            if (url != null) webView?.loadUrl(url)
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        reclamp()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        saveState()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        saveState()
        prefs.unregisterListener(prefListener)
        destroyWindow()
        isRunning = false
        requestTileRefresh()
        super.onDestroy()
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Floating browser", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val close = PendingIntent.getService(
            this, 1,
            Intent(this, FloatingBrowserService::class.java).setAction(ACTION_CLOSE),
            PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_browser)
            .setContentTitle("Floating Browser is open")
            .setContentText("Tap Close to dismiss the browser window")
            .setContentIntent(open)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_close), "Close", close
                ).build()
            )
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun requestTileRefresh() {
        try {
            TileService.requestListeningState(this, ComponentName(this, BrowserTileService::class.java))
        } catch (e: Exception) {
            // tile not added: nothing to refresh
        }
    }

    // ------------------------------------------------------------------ window

    private fun createWindow(initialUrl: String?) {
        val ui: Context = ContextThemeWrapper(this, R.style.OverlayTheme)
        val screen = screenSize()
        val lo = min(minW, screen.x)
        val loH = min(minH, screen.y)

        var w = prefs.winW
        var h = prefs.winH
        if (w <= 0) w = min((screen.x * 0.92f).toInt(), dp(420))
        if (h <= 0) h = min((screen.y * 0.55f).toInt(), dp(520))
        w = clamp(w, lo, screen.x)
        h = clamp(h, loH, screen.y)
        var px = prefs.winX
        var py = prefs.winY
        if (px < 0) px = (screen.x - w) / 2
        if (py < 0) py = dp(72)
        px = clamp(px, 0, screen.x - w)
        py = clamp(py, 0, screen.y - h)

        val lp = WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = px
        lp.y = py
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE

        // ---- root + rounded clipping
        val r = BrowserRoot(ui)
        r.background = rounded(C_SURFACE, 16, C_STROKE)
        r.outlineProvider = ViewOutlineProvider.BACKGROUND
        r.clipToOutline = true

        val col = LinearLayout(ui)
        col.orientation = LinearLayout.VERTICAL
        col.isFocusableInTouchMode = true
        r.addView(col, FrameLayout.LayoutParams(-1, -1))

        // ---- title bar: drag handle | address bar | close
        val titleBar = LinearLayout(ui)
        titleBar.orientation = LinearLayout.HORIZONTAL
        titleBar.gravity = Gravity.CENTER_VERTICAL
        titleBar.setBackgroundColor(C_BAR)
        titleBar.setPadding(dp(2), 0, dp(2), 0)

        val dragBtn = iconButton(ui, R.drawable.ic_drag, "Move window")
        val url = EditText(ui)
        url.setSingleLine(true)
        url.textSize = 13f
        url.setTextColor(C_TEXT)
        url.setHintTextColor(C_HINT)
        url.hint = "Search or enter address"
        url.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        url.imeOptions = EditorInfo.IME_ACTION_GO
        url.background = rounded(C_FIELD, 16, null)
        url.setPadding(dp(12), 0, dp(12), 0)
        url.setSelectAllOnFocus(true)
        url.gravity = Gravity.CENTER_VERTICAL
        url.setOnEditorActionListener { v, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER)
            ) {
                navigate(v.text.toString())
                true
            } else {
                false
            }
        }
        val closeBtn = iconButton(ui, R.drawable.ic_close, "Close browser")
        titleBar.addView(dragBtn, LinearLayout.LayoutParams(dp(36), dp(40)))
        titleBar.addView(url, LinearLayout.LayoutParams(0, dp(32), 1f))
        titleBar.addView(closeBtn, LinearLayout.LayoutParams(dp(36), dp(40)))
        col.addView(titleBar, LinearLayout.LayoutParams(-1, dp(40)))

        // ---- navigation bar
        val navBar = LinearLayout(ui)
        navBar.orientation = LinearLayout.HORIZONTAL
        navBar.setBackgroundColor(C_BAR)
        val back = iconButton(ui, R.drawable.ic_back, "Back")
        val fwd = iconButton(ui, R.drawable.ic_forward, "Forward")
        val reload = iconButton(ui, R.drawable.ic_reload, "Reload")
        val home = iconButton(ui, R.drawable.ic_home, "Home")
        val star = iconButton(ui, R.drawable.ic_star, "Bookmark this page")
        val more = iconButton(ui, R.drawable.ic_more, "Settings")
        for (b in listOf(back, fwd, reload, home, star, more)) {
            navBar.addView(b, LinearLayout.LayoutParams(0, dp(36), 1f))
        }
        col.addView(navBar, LinearLayout.LayoutParams(-1, dp(36)))

        // ---- progress bar
        val bar = ProgressBar(ui, null, android.R.attr.progressBarStyleHorizontal)
        bar.max = 100
        bar.progressTintList = ColorStateList.valueOf(C_ACCENT)
        bar.visibility = View.INVISIBLE
        col.addView(bar, LinearLayout.LayoutParams(-1, dp(2)))

        // ---- web view
        val wv = WebView(ui)
        wv.setBackgroundColor(C_SURFACE)
        configureWebView(wv, ui)
        col.addView(wv, LinearLayout.LayoutParams(-1, 0, 1f))

        // ---- settings menu (drawn inside the window; PopupMenu can't be used from a service)
        val panel = LinearLayout(ui)
        panel.orientation = LinearLayout.VERTICAL
        panel.background = rounded(C_MENU, 12, C_STROKE)
        panel.elevation = dp(8).toFloat()
        panel.setPadding(0, dp(4), 0, dp(4))
        panel.visibility = View.GONE
        panel.addView(menuRow(ui, "Reload") { wv.reload() })
        panel.addView(menuRow(ui, "Home") { wv.loadUrl(UrlUtils.HOME_URL) })
        val deskRow = LinearLayout(ui)
        deskRow.orientation = LinearLayout.HORIZONTAL
        deskRow.gravity = Gravity.CENTER_VERTICAL
        deskRow.setPadding(dp(16), dp(4), dp(12), dp(4))
        val deskLabel = TextView(ui)
        deskLabel.text = "Desktop mode"
        deskLabel.textSize = 14f
        deskLabel.setTextColor(C_TEXT)
        val sw = Switch(ui)
        sw.isChecked = prefs.desktopMode
        sw.setOnCheckedChangeListener { _, checked ->
            prefs.desktopMode = checked
            applyDesktopMode(checked, reload = true)
            panel.visibility = View.GONE
        }
        deskRow.addView(deskLabel, LinearLayout.LayoutParams(0, -2, 1f))
        deskRow.addView(sw, LinearLayout.LayoutParams(-2, -2))
        panel.addView(deskRow, LinearLayout.LayoutParams(dp(200), dp(44)))
        val panelLp = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END)
        panelLp.topMargin = dp(78)
        panelLp.marginEnd = dp(8)
        r.addView(panel, panelLp)

        // ---- resize handle (bottom-right corner)
        val resize = ImageView(ui)
        resize.setImageResource(R.drawable.ic_resize)
        resize.setColorFilter(C_HINT)
        resize.setPadding(dp(6), dp(6), dp(6), dp(6))
        resize.contentDescription = "Resize window"
        r.addView(resize, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.BOTTOM or Gravity.END))

        // ---- keep references
        root = r
        column = col
        params = lp
        webView = wv
        urlBar = url
        progressBar = bar
        backBtn = back
        forwardBtn = fwd
        starBtn = star
        menuPanel = panel
        desktopSwitch = sw
        closing = false

        // ---- actions
        back.setOnClickListener { if (wv.canGoBack()) wv.goBack() }
        fwd.setOnClickListener { if (wv.canGoForward()) wv.goForward() }
        reload.setOnClickListener { wv.reload() }
        home.setOnClickListener { wv.loadUrl(UrlUtils.HOME_URL) }
        star.setOnClickListener { addBookmark() }
        more.setOnClickListener {
            panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        closeBtn.setOnClickListener { closeBrowser() }
        attachDrag(dragBtn)
        attachResize(resize)

        applyDesktopMode(prefs.desktopMode, reload = false)

        try {
            wm.addView(r, lp)
        } catch (e: Exception) {
            toast("Couldn't show the floating browser")
            destroyWindow()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        r.alpha = 0f
        r.scaleX = 0.92f
        r.scaleY = 0.92f
        r.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160).start()
        col.requestFocus()

        wv.loadUrl(initialUrl ?: prefs.lastUrl ?: UrlUtils.HOME_URL)
        refreshNav()
        requestTileRefresh()
    }

    /** Root view: swallows BACK so it navigates the page instead of leaking to the game. */
    private inner class BrowserRoot(ctx: Context) : FrameLayout(ctx) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) {
                    val panel = menuPanel
                    val wv = webView
                    if (panel != null && panel.visibility == View.VISIBLE) {
                        panel.visibility = View.GONE
                    } else if (wv != null && wv.canGoBack()) {
                        wv.goBack()
                    }
                }
                return true
            }
            return super.dispatchKeyEvent(event)
        }
    }

    private fun configureWebView(wv: WebView, ui: Context) {
        val s = wv.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.useWideViewPort = true
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.setSupportMultipleWindows(false)
        mobileUa = WebSettings.getDefaultUserAgent(ui)
            .replace("; wv", "")
            .replace("Version/4.0 ", "")

        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, true)

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val scheme = request?.url?.scheme?.lowercase()
                // Stay inside the window: only web pages are opened; app links are ignored.
                return !(scheme == "http" || scheme == "https")
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                currentFavicon = favicon
                if (url != null && urlBar?.hasFocus() != true) urlBar?.setText(url)
                progressBar?.visibility = View.VISIBLE
                refreshNav()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                progressBar?.visibility = View.INVISIBLE
                if (view != null && prefs.desktopMode) {
                    view.evaluateJavascript(
                        "(function(){var m=document.querySelector('meta[name=viewport]');" +
                            "if(m){m.setAttribute('content','width=1024');}})();",
                        null
                    )
                }
                if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                    prefs.lastUrl = url
                    if (urlBar?.hasFocus() != true) urlBar?.setText(url)
                }
                refreshNav()
            }

            override fun onReceivedError(
                view: WebView?, request: WebResourceRequest?, error: WebResourceError?
            ) {
                if (request != null && request.isForMainFrame) {
                    showError(request.url.toString(), error?.description?.toString() ?: "Unknown error")
                }
            }

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                handler?.cancel()
                showError(error?.url ?: "", "Secure connection failed (certificate problem)")
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progressBar?.progress = newProgress
                progressBar?.visibility = if (newProgress < 100) View.VISIBLE else View.INVISIBLE
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                currentTitle = title ?: ""
            }

            override fun onReceivedIcon(view: WebView?, icon: Bitmap?) {
                if (icon != null) currentFavicon = icon
            }
        }
    }

    private fun applyDesktopMode(enabled: Boolean, reload: Boolean) {
        val wv = webView ?: return
        if (appliedDesktop == enabled) return
        appliedDesktop = enabled
        val s = wv.settings
        s.userAgentString = if (enabled) DESKTOP_UA else mobileUa
        s.useWideViewPort = true
        s.loadWithOverviewMode = enabled
        if (reload) wv.reload()
    }

    private fun showError(failingUrl: String, message: String) {
        val safeUrl = TextUtils.htmlEncode(failingUrl)
        val safeMsg = TextUtils.htmlEncode(message)
        val html = "<html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<style>body{background:#14171c;color:#e8eaed;font-family:sans-serif;padding:24px;text-align:center}" +
            "h2{margin-top:36px}p{color:#8a93a0;word-break:break-all}" +
            "a{display:inline-block;margin-top:16px;padding:10px 22px;border-radius:20px;" +
            "background:#5b8cff;color:#fff;text-decoration:none}</style></head><body>" +
            "<h2>Can't open this page</h2><p>$safeMsg</p><p>$safeUrl</p>" +
            "<a href=\"$safeUrl\">Try again</a></body></html>"
        webView?.loadDataWithBaseURL(failingUrl, html, "text/html", "utf-8", failingUrl)
    }

    // ------------------------------------------------------------------ actions

    private fun navigate(input: String) {
        webView?.loadUrl(UrlUtils.resolve(input))
        hideKeyboard()
        column?.requestFocus()
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(root?.windowToken, 0)
    }

    private fun refreshNav() {
        val wv = webView ?: return
        backBtn?.alpha = if (wv.canGoBack()) 1f else 0.35f
        forwardBtn?.alpha = if (wv.canGoForward()) 1f else 0.35f
        val u = wv.url
        val marked = u != null && prefs.isBookmarked(u)
        starBtn?.setImageResource(if (marked) R.drawable.ic_star_filled else R.drawable.ic_star)
        starBtn?.setColorFilter(if (marked) C_ACCENT else C_ICON)
    }

    private fun addBookmark() {
        val wv = webView ?: return
        val u = wv.url
        if (u == null || !(u.startsWith("http://") || u.startsWith("https://"))) {
            toast("Nothing to bookmark yet")
            return
        }
        val title = (wv.title ?: currentTitle).ifBlank { UrlUtils.host(u) }
        val icon = Icons.encode(currentFavicon ?: wv.favicon)
        val added = prefs.addBookmark(Bookmark(u, title, icon))
        toast(if (added) "Bookmark saved" else "Already bookmarked")
        refreshNav()
    }

    private fun closeBrowser() {
        if (closing) return
        val r = root
        if (r == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        closing = true
        saveState()
        hideKeyboard()
        r.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(140).withEndAction {
            destroyWindow()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }.start()
    }

    private fun bringToFront() {
        val r = root ?: return
        val lp = params ?: return
        try {
            wm.removeViewImmediate(r)
            wm.addView(r, lp)
            r.alpha = 1f
            r.scaleX = 1f
            r.scaleY = 1f
        } catch (e: Exception) {
            // already attached: nothing to do
        }
    }

    private fun saveState() {
        val lp = params
        if (lp != null) prefs.saveWindow(lp.x, lp.y, lp.width, lp.height)
        val u = webView?.url
        if (u != null && (u.startsWith("http://") || u.startsWith("https://"))) prefs.lastUrl = u
        try {
            CookieManager.getInstance().flush()
        } catch (e: Exception) {
            // ignore
        }
    }

    private fun destroyWindow() {
        val r = root
        if (r != null) {
            try {
                wm.removeViewImmediate(r)
            } catch (e: Exception) {
                // not attached
            }
        }
        val wv = webView
        if (wv != null) {
            wv.stopLoading()
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.destroy()
        }
        root = null
        column = null
        params = null
        webView = null
        urlBar = null
        progressBar = null
        backBtn = null
        forwardBtn = null
        starBtn = null
        menuPanel = null
        desktopSwitch = null
        appliedDesktop = null
    }

    // ------------------------------------------------------------------ drag & resize

    private fun attachDrag(handle: View) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        handle.setOnTouchListener { _, e ->
            val lp = params
            if (lp == null) {
                false
            } else {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = lp.x
                        startY = lp.y
                        touchX = e.rawX
                        touchY = e.rawY
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val s = screenSize()
                        lp.x = clamp(startX + (e.rawX - touchX).toInt(), 0, s.x - lp.width)
                        lp.y = clamp(startY + (e.rawY - touchY).toInt(), 0, s.y - lp.height)
                        updateLayout()
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        saveState()
                        true
                    }
                    else -> false
                }
            }
        }
    }

    private fun attachResize(handle: View) {
        var startW = 0
        var startH = 0
        var touchX = 0f
        var touchY = 0f
        handle.setOnTouchListener { _, e ->
            val lp = params
            if (lp == null) {
                false
            } else {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startW = lp.width
                        startH = lp.height
                        touchX = e.rawX
                        touchY = e.rawY
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val s = screenSize()
                        lp.width = clamp(startW + (e.rawX - touchX).toInt(), min(minW, s.x), s.x - lp.x)
                        lp.height = clamp(startH + (e.rawY - touchY).toInt(), min(minH, s.y), s.y - lp.y)
                        updateLayout()
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        saveState()
                        true
                    }
                    else -> false
                }
            }
        }
    }

    private fun updateLayout() {
        val r = root ?: return
        val lp = params ?: return
        try {
            wm.updateViewLayout(r, lp)
        } catch (e: Exception) {
            // window already gone
        }
    }

    /** After rotation the screen size changes: keep the window fully visible. */
    private fun reclamp() {
        val lp = params ?: return
        val s = screenSize()
        lp.width = clamp(lp.width, min(minW, s.x), s.x)
        lp.height = clamp(lp.height, min(minH, s.y), s.y)
        lp.x = clamp(lp.x, 0, s.x - lp.width)
        lp.y = clamp(lp.y, 0, s.y - lp.height)
        updateLayout()
    }

    // ------------------------------------------------------------------ helpers

    private fun screenSize(): Point {
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            Point(b.width(), b.height())
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            Point(dm.widthPixels, dm.heightPixels)
        }
    }

    private fun clamp(v: Int, lo: Int, hi: Int): Int = max(lo, min(hi, v))

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun toast(msg: String) {
        Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
    }

    private fun rounded(color: Int, radiusDp: Int, stroke: Int?): GradientDrawable {
        val d = GradientDrawable()
        d.shape = GradientDrawable.RECTANGLE
        d.cornerRadius = dp(radiusDp).toFloat()
        d.setColor(color)
        if (stroke != null) d.setStroke(dp(1), stroke)
        return d
    }

    private fun iconButton(ui: Context, res: Int, desc: String): ImageButton {
        val b = ImageButton(ui)
        b.setImageResource(res)
        b.contentDescription = desc
        b.scaleType = ImageView.ScaleType.CENTER_INSIDE
        b.setColorFilter(C_ICON)
        b.setPadding(dp(9), dp(9), dp(9), dp(9))
        b.background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, null)
        return b
    }

    private fun menuRow(ui: Context, label: String, onClick: () -> Unit): TextView {
        val t = TextView(ui)
        t.text = label
        t.textSize = 14f
        t.setTextColor(C_TEXT)
        t.gravity = Gravity.CENTER_VERTICAL
        t.setPadding(dp(16), 0, dp(16), 0)
        t.minimumHeight = dp(44)
        t.layoutParams = LinearLayout.LayoutParams(dp(200), dp(44))
        t.background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, ColorDrawable(Color.WHITE))
        t.setOnClickListener {
            menuPanel?.visibility = View.GONE
            onClick()
        }
        return t
    }
}
