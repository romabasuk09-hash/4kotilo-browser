package com.fourkotilo.browser

import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.*
import android.widget.*
import android.graphics.Typeface

class MainActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var address: EditText
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private var homeMode = true

    private val bg = Color.rgb(10, 12, 20)
    private val panel = Color.rgb(20, 24, 38)
    private val cyan = Color.rgb(0, 229, 255)
    private val purple = Color.rgb(170, 90, 255)
    private val white = Color.rgb(240, 244, 255)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        buildUi()
        showHome()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        val brand = TextView(this).apply {
            text = "4KOTILO  //  BROWSER"
            textSize = 18f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setTextColor(cyan)
            letterSpacing = 0.12f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(10))
        }
        root.addView(brand, LinearLayout.LayoutParams(-1, dp(42)))

        val addressRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(panel)
            setPadding(dp(10), 0, dp(6), 0)
        }
        address = EditText(this).apply {
            hint = "Пошук або адреса сайту..."
            setHintTextColor(Color.GRAY)
            setTextColor(white)
            textSize = 14f
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_GO
            setBackgroundColor(Color.TRANSPARENT)
            setSelectAllOnFocus(false)
            setOnEditorActionListener { _, action, event ->
                if (action == EditorInfo.IME_ACTION_GO ||
                    (event?.keyCode == KeyEvent.KEYCODE_ENTER)) {
                    navigate(text.toString())
                    true
                } else false
            }
        }
        addressRow.addView(address, LinearLayout.LayoutParams(0, dp(48), 1f))
        val go = button("GO", cyan, bg) { navigate(address.text.toString()) }
        addressRow.addView(go, LinearLayout.LayoutParams(dp(52), dp(38)))
        val addressLp = LinearLayout.LayoutParams(-1, dp(52))
        addressLp.bottomMargin = dp(8)
        root.addView(addressRow, addressLp)

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(cyan)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(panel)
            visibility = View.GONE
        }
        root.addView(progress, LinearLayout.LayoutParams(-1, dp(3)))

        web = WebView(this).apply {
            setBackgroundColor(Color.WHITE)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val url = request.url.toString()
                    return if (url.startsWith("http://") || url.startsWith("https://")) false else true
                }
                override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                    homeMode = false
                    address.setText(url)
                    this@MainActivity.progress.visibility = View.VISIBLE
                    status.text = "ЗАВАНТАЖЕННЯ..."
                }
                override fun onPageFinished(view: WebView, url: String) {
                    address.setText(url)
                    this@MainActivity.progress.visibility = View.GONE
                    status.text = "СИСТЕМА ГОТОВА"
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    this@MainActivity.progress.progress = newProgress
                    if (newProgress >= 100) this@MainActivity.progress.visibility = View.GONE
                }
            }
            setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
                try {
                    val request = DownloadManager.Request(Uri.parse(url))
                        .setMimeType(mimeType)
                        .addRequestHeader("User-Agent", userAgent)
                        .setTitle(URLUtil.guessFileName(url, contentDisposition, mimeType))
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(
                            Environment.DIRECTORY_DOWNLOADS,
                            URLUtil.guessFileName(url, contentDisposition, mimeType)
                        )
                    (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
                    Toast.makeText(this@MainActivity, "Завантаження розпочато", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                    Toast.makeText(this@MainActivity, "Не вдалося почати завантаження", Toast.LENGTH_SHORT).show()
                }
            }
        }
        root.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))

        status = TextView(this).apply {
            text = "СИСТЕМА ГОТОВА"
            textSize = 10f
            letterSpacing = 0.14f
            setTextColor(cyan)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(5), dp(4), dp(2))
        }
        root.addView(status, LinearLayout.LayoutParams(-1, dp(22)))

        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, 0)
        }
        nav.addView(button("‹", white, panel) { if (web.canGoBack()) web.goBack() }, weightLp())
        nav.addView(button("›", white, panel) { if (web.canGoForward()) web.goForward() }, weightLp())
        nav.addView(button("⌂", cyan, panel) { showHome() }, weightLp())
        nav.addView(button("↻", white, panel) { web.reload() }, weightLp())
        nav.addView(button("＋", purple, panel) {
            address.setText("")
            address.requestFocus()
            showHome()
        }, weightLp())
        root.addView(nav, LinearLayout.LayoutParams(-1, dp(48)))

        setContentView(root)
    }

    private fun weightLp() = LinearLayout.LayoutParams(0, dp(42), 1f).apply {
        marginStart = dp(3); marginEnd = dp(3)
    }

    private fun button(label: String, foreground: Int, background: Int, action: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(foreground)
            setBackgroundColor(background)
            setOnClickListener { action() }
        }
    }

    private fun navigate(raw: String) {
        var value = raw.trim()
        if (value.isEmpty()) return
        val url = when {
            value.startsWith("http://") || value.startsWith("https://") -> value
            value.contains(" ") || !value.contains(".") -> "https://www.google.com/search?q=" + Uri.encode(value)
            else -> "https://$value"
        }
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(address.windowToken, 0)
        web.loadUrl(url)
    }

    private fun showHome() {
        homeMode = true
        val html = """
            <!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
            *{box-sizing:border-box}body{margin:0;background:#0a0c14;color:#f0f4ff;font-family:Arial,sans-serif;
            min-height:100vh;display:flex;align-items:center;justify-content:center;text-align:center}
            .wrap{width:100%;padding:24px}.logo{font-size:35px;font-weight:900;letter-spacing:3px;color:#00e5ff;
            text-shadow:0 0 18px #00aaff}.sub{color:#aab1c8;letter-spacing:4px;font-size:10px;margin:8px 0 38px}
            .line{height:2px;width:80px;margin:0 auto 30px;background:linear-gradient(90deg,#00e5ff,#aa5aff)}
            .hint{color:#8992aa;font-size:13px;line-height:1.7}.tag{margin-top:38px;color:#aa5aff;font-size:11px;letter-spacing:2px}
            </style></head><body><div class="wrap"><div class="logo">4KOTILO</div>
            <div class="sub">GAMING BROWSER</div><div class="line"></div>
            <div class="hint">Введи адресу або пошуковий запит<br>у панелі зверху, щоб почати.</div>
            <div class="tag">ENTER THE WEB // PLAY YOUR WAY</div></div></body></html>
        """.trimIndent()
        web.loadDataWithBaseURL("https://4kotilo.local/", html, "text/html", "UTF-8", null)
        address.setText("")
        status.text = "ГОЛОВНЕ МЕНЮ"
    }

    @Deprecated("Deprecated in Android")
    override fun onBackPressed() {
        if (::web.isInitialized && web.canGoBack() && !homeMode) web.goBack()
        else super.onBackPressed()
    }

    override fun onDestroy() {
        if (::web.isInitialized) {
            web.stopLoading()
            web.destroy()
        }
        super.onDestroy()
    }
}
