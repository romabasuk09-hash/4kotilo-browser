package com.fourkotilo.browser

import android.app.Activity
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.*
import android.widget.*
import org.json.JSONArray
import java.io.ByteArrayInputStream

class MainActivity : Activity() {
    private lateinit var frame: FrameLayout
    private lateinit var root: LinearLayout
    private lateinit var web: WebView
    private lateinit var address: EditText
    private lateinit var clearBtn: TextView
    private lateinit var suggestList: ListView
    private lateinit var bar: View
    private lateinit var backBtn: TextView
    private lateinit var fwdBtn: TextView
    private val suggestions = ArrayList<String>()
    private lateinit var suggestAdapter: ArrayAdapter<String>

    private val cache = object : LinkedHashMap<String, String>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 40
    }
    private val handler = Handler(Looper.getMainLooper())
    private var suggestId = 0
    private var suppress = false
    private var customView: View? = null
    private var customCb: WebChromeClient.CustomViewCallback? = null
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private var desktop = false
    @Volatile private var blocked = 0
    private var lite = false
    private var night = false
    private val prefs by lazy { getSharedPreferences("k", MODE_PRIVATE) }
    private val heavyRe = Regex("\\.(jpe?g|png|gif|webp|avif|svg|mp4|webm|m4v|woff2?|ttf|otf)$")

    private val bg = Color.rgb(2, 10, 5)
    private val panel = Color.rgb(8, 22, 14)
    private val cyan = Color.rgb(0, 255, 102)
    private val purple = Color.rgb(157, 255, 0)
    private val white = Color.rgb(214, 255, 230)
    private val dim = Color.rgb(90, 130, 105)

    private val adHosts = listOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.",
        "google-analytics.com", "googletagmanager.com", "adnxs.com", "taboola.com", "outbrain.com",
        "scorecardresearch.com", "criteo.com", "adsrvr.org", "moatads.com", "amazon-adsystem.com"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        lite = prefs.getBoolean("lite", false)
        night = prefs.getBoolean("night", false)
        buildUi()
        val d = intent?.data
        if (d != null && (d.scheme == "http" || d.scheme == "https")) web.loadUrl(d.toString())
        else web.loadUrl("https://${Pages.HOST}/")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val d = intent.data
        if (d != null && (d.scheme == "http" || d.scheme == "https")) web.loadUrl(d.toString())
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, r: Int, stroke: Int = 0, sw: Int = 1) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(r).toFloat()
        if (stroke != 0) setStroke(dp(sw), stroke)
    }

    @Suppress("DEPRECATION")
    private fun buildUi() {
        frame = FrameLayout(this).apply { setBackgroundColor(bg) }
        frame.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(i.left, i.top, i.right, i.bottom)
            } else {
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // address pill
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(panel, 26, Color.argb(130, 0, 255, 102), 1)
            setPadding(dp(16), 0, dp(6), 0)
        }
        pill.addView(TextView(this).apply { text = "⌕"; textSize = 20f; setTextColor(cyan) })
        address = EditText(this).apply {
            hint = "Пошук або адреса сайту"
            setHintTextColor(dim)
            setTextColor(white)
            textSize = 15f
            setSingleLine(true)
            background = null
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setSelectAllOnFocus(true)
            setPadding(dp(10), dp(12), dp(6), dp(12))
        }
        pill.addView(address, LinearLayout.LayoutParams(0, -2, 1f))
        clearBtn = TextView(this).apply {
            text = "✕"; textSize = 16f; setTextColor(dim); gravity = Gravity.CENTER
            visibility = View.GONE
            setOnClickListener { address.setText(""); address.requestFocus() }
        }
        pill.addView(clearBtn, LinearLayout.LayoutParams(dp(40), dp(40)))
        top.addView(pill, LinearLayout.LayoutParams(-1, dp(48)))
        root.addView(top, LinearLayout.LayoutParams(-1, -2))

        // gradient progress
        val barHost = FrameLayout(this)
        bar = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(cyan, purple))
            visibility = View.INVISIBLE
        }
        barHost.addView(bar, FrameLayout.LayoutParams(0, dp(3)))
        root.addView(barHost, LinearLayout.LayoutParams(-1, dp(3)))

        // web + suggestions
        val center = FrameLayout(this)
        web = WebView(this).apply { setBackgroundColor(bg) }
        setupWeb()
        center.addView(web, FrameLayout.LayoutParams(-1, -1))
        suggestAdapter = object : ArrayAdapter<String>(this, 0, suggestions) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = (convertView as? TextView) ?: TextView(context).apply {
                    textSize = 16f; setTextColor(white)
                    setPadding(dp(20), dp(14), dp(20), dp(14))
                }
                tv.text = "⌕   " + getItem(position)
                return tv
            }
        }
        suggestList = ListView(this).apply {
            setBackgroundColor(Color.rgb(5, 16, 10))
            divider = null
            visibility = View.GONE
            adapter = suggestAdapter
            setOnItemClickListener { _, _, pos, _ -> navigate(suggestions[pos]) }
        }
        center.addView(suggestList, FrameLayout.LayoutParams(-1, -2))
        root.addView(center, LinearLayout.LayoutParams(-1, 0, 1f))

        // bottom nav
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(bg)
        }
        backBtn = navBtn("‹") { if (web.canGoBack()) web.goBack() }
        fwdBtn = navBtn("›") { if (web.canGoForward()) web.goForward() }
        nav.addView(backBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
        nav.addView(fwdBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
        nav.addView(navBtn("⌂") { web.loadUrl("https://${Pages.HOST}/") }.also { it.setTextColor(cyan) }, LinearLayout.LayoutParams(0, dp(48), 1f))
        nav.addView(navBtn("↻") { reload() }, LinearLayout.LayoutParams(0, dp(48), 1f))
        val menuBtn = navBtn("⋮") { }
        menuBtn.setTextColor(purple)
        menuBtn.setOnClickListener { showMenu(menuBtn) }
        nav.addView(menuBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
        root.addView(nav, LinearLayout.LayoutParams(-1, dp(48)))

        frame.addView(root, FrameLayout.LayoutParams(-1, -1))
        setContentView(frame)

        address.setOnEditorActionListener { _, action, event ->
            if (action == EditorInfo.IME_ACTION_GO || (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)) {
                navigate(address.text.toString()); true
            } else false
        }
        address.setOnFocusChangeListener { _, has -> if (!has) hideSuggest() }
        address.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                clearBtn.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                if (!suppress) requestSuggest(s?.toString() ?: "")
            }
        })
    }

    private fun navBtn(label: String, action: () -> Unit) = TextView(this).apply {
        text = label; textSize = 28f; gravity = Gravity.CENTER; setTextColor(white)
        typeface = Typeface.DEFAULT_BOLD
        setOnClickListener { action() }
    }

    private fun setAddress(t: String) { suppress = true; address.setText(t); suppress = false }

    private fun enc(s: String) = Pages.enc(s)

    private fun hideKeyboard() =
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(address.windowToken, 0)

    private fun hideSuggest() { suggestList.visibility = View.GONE; suggestId++ }

    private fun requestSuggest(q: String) {
        val id = ++suggestId
        handler.removeCallbacksAndMessages(null)
        if (q.isBlank() || !address.hasFocus()) { suggestList.visibility = View.GONE; return }
        handler.postDelayed({
            Thread {
                val list = try {
                    val arr = JSONArray(Pages.http("https://duckduckgo.com/ac/?kl=wt-wt&q=" + enc(q)))
                    (0 until minOf(arr.length(), 7)).map { arr.getJSONObject(it).getString("phrase") }
                } catch (e: Exception) { emptyList() }
                runOnUiThread {
                    if (id == suggestId && address.hasFocus() && list.isNotEmpty()) {
                        suggestions.clear(); suggestions.addAll(list)
                        suggestAdapter.notifyDataSetChanged()
                        suggestList.visibility = View.VISIBLE
                    }
                }
            }.start()
        }, 220)
    }

    private fun navigate(raw: String) {
        val v = raw.trim()
        if (v.isEmpty()) return
        hideKeyboard(); hideSuggest(); address.clearFocus(); web.requestFocus()
        val url = when {
            v.startsWith("http://") || v.startsWith("https://") -> v
            !v.contains(" ") && v.contains(".") && !v.endsWith(".") -> "https://$v"
            else -> "https://${Pages.HOST}/s?q=${enc(v)}&t=web"
        }
        web.loadUrl(url)
    }

    private fun reload() {
        val u = web.url ?: return
        if (Uri.parse(u).host == Pages.HOST) synchronized(cache) { cache.remove(u) }
        web.reload()
    }

    private fun updateAddress(url: String?) {
        if (url == null || address.hasFocus()) return
        val u = Uri.parse(url)
        val txt = if (u.host == Pages.HOST) (if (u.path == "/s") u.getQueryParameter("q") ?: "" else "") else url.removePrefix("https://")
        setAddress(txt)
    }

    private fun updateNav() {
        backBtn.alpha = if (web.canGoBack()) 1f else 0.3f
        fwdBtn.alpha = if (web.canGoForward()) 1f else 0.3f
    }

    private fun applyModes() {
        val js = "(function(){function m(id,css,on){var e=document.getElementById(id);if(on){if(!e){e=document.createElement('style');e.id=id;e.textContent=css;(document.head||document.documentElement).appendChild(e);}}else if(e){e.remove();}}" +
            "var own=location.hostname==='${Pages.HOST}';" +
            "m('k-lite','*{animation:none!important;transition:none!important}video,iframe,canvas,[autoplay]{display:none!important}*{background-image:none!important}',$lite);" +
            "m('k-night','html{filter:invert(1) hue-rotate(180deg)!important;background:#fff}img,video,picture,canvas{filter:invert(1) hue-rotate(180deg)!important}',$night&&!own);})();"
        web.evaluateJavascript(js, null)
    }

    private fun setBar(p: Int) {
        val lp = bar.layoutParams
        lp.width = resources.displayMetrics.widthPixels * p / 100
        bar.layoutParams = lp
    }

    private fun showMenu(anchor: View) {
        val m = PopupMenu(this, anchor)
        m.menu.add(0, 6, 0, if (lite) "Легкий режим: УВІМК ✓" else "Легкий режим: вимк")
        m.menu.add(0, 7, 1, "Режим читання")
        m.menu.add(0, 8, 2, if (night) "Нічний режим сайтів: УВІМК ✓" else "Нічний режим сайтів: вимк")
        m.menu.add(0, 3, 3, if (desktop) "Мобільна версія сайту" else "Версія для ПК")
        m.menu.add(0, 1, 4, "Поділитись посиланням")
        m.menu.add(0, 2, 5, "Копіювати адресу")
        m.menu.add(0, 4, 6, "Очистити дані (кеш, cookies)")
        m.menu.add(0, 5, 7, "Заблоковано запитів: $blocked")
        m.setOnMenuItemClickListener {
            val u = web.url ?: ""
            when (it.itemId) {
                1 -> startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, u) }, "Поділитись"))
                2 -> {
                    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("url", u))
                    Toast.makeText(this, "Скопійовано", Toast.LENGTH_SHORT).show()
                }
                3 -> {
                    desktop = !desktop
                    web.settings.userAgentString = if (desktop)
                        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36" else null
                    web.settings.useWideViewPort = desktop
                    web.settings.loadWithOverviewMode = desktop
                    reload()
                }
                6 -> {
                    lite = !lite
                    prefs.edit().putBoolean("lite", lite).apply()
                    Toast.makeText(this, if (lite) "Легкий режим: без картинок, відео і анімацій" else "Легкий режим вимкнено", Toast.LENGTH_SHORT).show()
                    reload()
                }
                7 -> web.evaluateJavascript(Pages.READER_JS, null)
                8 -> {
                    night = !night
                    prefs.edit().putBoolean("night", night).apply()
                    applyModes()
                }
                4 -> {
                    web.clearCache(true)
                    CookieManager.getInstance().removeAllCookies(null)
                    WebStorage.getInstance().deleteAllData()
                    synchronized(cache) { cache.clear() }
                    Toast.makeText(this, "Очищено", Toast.LENGTH_SHORT).show()
                }
            }
            true
        }
        m.show()
    }

    private fun setupWeb() {
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            displayZoomControls = false
            builtInZoomControls = true
            setSupportZoom(true)
            allowFileAccess = false
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                if (url.startsWith("http://") || url.startsWith("https://")) return false
                val s = request.url.scheme ?: ""
                if (s in listOf("mailto", "tel", "sms", "market", "geo")) {
                    try { startActivity(Intent(Intent.ACTION_VIEW, request.url)) } catch (e: Exception) { }
                }
                return true
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val u = request.url
                val h = u.host ?: ""
                if (h == Pages.HOST) {
                    if (!request.isForMainFrame) return WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                    val full = u.toString()
                    val cached = synchronized(cache) { cache[full] }
                    val html = cached ?: run {
                        val (built, ok) = if (u.path == "/s")
                            Pages.searchHtml(u.getQueryParameter("q") ?: "", u.getQueryParameter("t") ?: "web", u.getQueryParameter("p")?.toIntOrNull() ?: 1)
                        else Pair(Pages.homeHtml(), true)
                        if (ok) synchronized(cache) { cache[full] = built }
                        built
                    }
                    return WebResourceResponse("text/html", "UTF-8", ByteArrayInputStream(html.toByteArray()))
                }
                if (adHosts.any { h.endsWith(it) || h.contains(it) }) {
                    blocked++
                    return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                }
                if (lite && !request.isForMainFrame) {
                    val ref = request.requestHeaders["Referer"] ?: ""
                    val own = ref.contains(Pages.HOST) || h == "icons.duckduckgo.com"
                    val heavy = heavyRe.containsMatchIn((u.path ?: "").lowercase()) || (request.requestHeaders["Accept"] ?: "").startsWith("image/")
                    if (heavy && !own) {
                        blocked++
                        return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                    }
                }
                return null
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                updateAddress(url)
                bar.visibility = View.VISIBLE
                setBar(8)
            }

            override fun onPageFinished(view: WebView, url: String) {
                updateAddress(url)
                bar.visibility = View.INVISIBLE
                updateNav()
                applyModes()
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                setBar(maxOf(newProgress, 8))
                if (newProgress >= 70) applyModes()
                if (newProgress >= 100) bar.visibility = View.INVISIBLE
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (customView != null) { callback.onCustomViewHidden(); return }
                customView = view; customCb = callback
                view.setBackgroundColor(Color.BLACK)
                frame.addView(view, FrameLayout.LayoutParams(-1, -1))
                root.visibility = View.GONE
            }

            override fun onHideCustomView() {
                customView?.let { frame.removeView(it) }
                customView = null
                root.visibility = View.VISIBLE
                customCb?.onCustomViewHidden()
                customCb = null
            }

            override fun onShowFileChooser(webView: WebView, filePathCallback: ValueCallback<Array<Uri>>, fileChooserParams: FileChooserParams): Boolean {
                fileCb?.onReceiveValue(null)
                fileCb = filePathCallback
                return try {
                    startActivityForResult(fileChooserParams.createIntent(), 77); true
                } catch (e: Exception) { fileCb = null; false }
            }
        }
        web.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            try {
                val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
                val request = DownloadManager.Request(Uri.parse(url))
                    .setMimeType(mimeType)
                    .addRequestHeader("User-Agent", userAgent)
                    .addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url) ?: "")
                    .setTitle(name)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
                Toast.makeText(this, "Завантаження розпочато", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Не вдалося почати завантаження", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Deprecated("Deprecated in Android")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 77) {
            fileCb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
            fileCb = null
        }
    }

    @Deprecated("Deprecated in Android")
    override fun onBackPressed() {
        when {
            customView != null -> web.webChromeClient?.onHideCustomView()
            suggestList.visibility == View.VISIBLE -> { hideSuggest(); address.clearFocus() }
            web.canGoBack() -> web.goBack()
            else -> super.onBackPressed()
        }
    }

    override fun onDestroy() {
        web.stopLoading()
        web.destroy()
        super.onDestroy()
    }
}
