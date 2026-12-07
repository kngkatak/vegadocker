package com.vega.app

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private val prefs by lazy { getSharedPreferences("vega_prefs", Context.MODE_PRIVATE) }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        window.statusBarColor = Color.parseColor("#0d1017")
        window.navigationBarColor = Color.parseColor("#151922")

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#0d1017"))
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                useWideViewPort = true
                loadWithOverviewMode = true
            }
        }
        setContentView(webView)

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.addJavascriptInterface(VegaBridge(), "VegaNative")
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.startsWith("vlc://") || url.startsWith("iina://") || url.startsWith("intent://")) {
                    openExternalUri(url)
                    return true
                }
                if (url.contains("/api/playlist.m3u")) {
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(Uri.parse(url), "audio/x-mpegurl")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    try {
                        startActivity(intent)
                        return true
                    } catch (_: Exception) {
                        // Fall through to DownloadManager
                    }
                }
                return false
            }
        }

        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            if (url.contains("/api/playlist.m3u")) {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(url), "audio/x-mpegurl")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    startActivity(intent)
                    return@setDownloadListener
                } catch (_: Exception) {}
            }
            try {
                val req = DownloadManager.Request(Uri.parse(url))
                val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                req.setMimeType(mimeType)
                val cookies = CookieManager.getInstance().getCookie(url)
                if (!cookies.isNullOrEmpty()) req.addRequestHeader("Cookie", cookies)
                req.addRequestHeader("User-Agent", userAgent)
                req.setTitle(fileName)
                req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                dm.enqueue(req)
                Toast.makeText(this, "Downloading $fileName", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                openExternalUri(url)
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                webView.evaluateJavascript("window.__vegaHandleBack ? window.__vegaHandleBack() : false") { result ->
                    if (result == "true") return@evaluateJavascript
                    if (webView.canGoBack()) {
                        webView.goBack()
                    } else {
                        promptServerUrl()
                    }
                }
            }
        })

        val savedUrl = prefs.getString("server_url", null)
        if (savedUrl.isNullOrBlank()) {
            promptServerUrl()
        } else {
            webView.loadUrl(savedUrl)
        }
    }

    inner class VegaBridge {
        @JavascriptInterface
        fun openCfSession(providerId: String, targetUrl: String) {
            runOnUiThread {
                showCfWebViewDialog(providerId, targetUrl)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun showCfWebViewDialog(providerId: String, targetUrl: String) {
        val urlToLoad = if (targetUrl.startsWith("http")) targetUrl else "https://net52.cc"
        val cfWebView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#0d1017"))
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
            }
            webChromeClient = WebChromeClient()
            webViewClient = WebViewClient()
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(cfWebView, true)
        cfWebView.loadUrl(urlToLoad)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Verify in App Browser")
            .setView(cfWebView)
            .setPositiveButton("Save Cookies") { _, _ ->
                val activeUrl = cfWebView.url ?: urlToLoad
                val cookies = CookieManager.getInstance().getCookie(activeUrl)
                    ?: CookieManager.getInstance().getCookie(urlToLoad)
                    ?: ""
                val ua = cfWebView.settings.userAgentString ?: ""
                val js = "window.__vegaReceiveCfSession && window.__vegaReceiveCfSession(" +
                    "${JSONObject.quote(providerId)}, ${JSONObject.quote(cookies)}, ${JSONObject.quote(ua)});"
                webView.evaluateJavascript(js, null)
                cfWebView.destroy()
            }
            .setNegativeButton("Cancel") { _, _ ->
                cfWebView.destroy()
            }
            .create()
        dialog.show()
        dialog.window?.setLayout(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            (resources.displayMetrics.heightPixels * 0.85).toInt()
        )
    }

    private fun openExternalUri(url: String) {
        try {
            val intent = if (url.startsWith("intent://")) {
                Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "No external player app found (install VLC)", Toast.LENGTH_SHORT).show()
        }
    }

    private fun promptServerUrl() {
        val input = EditText(this).apply {
            hint = "http://192.168.1.10:8765"
            setText(prefs.getString("server_url", "http://192.168.1.10:8765"))
            setSingleLine()
        }
        AlertDialog.Builder(this)
            .setTitle("Vega Server URL")
            .setMessage("Enter your Vega GUI server URL (press Back on home screen anytime to change):")
            .setView(input)
            .setCancelable(false)
            .setPositiveButton("Connect") { _, _ ->
                var url = input.text.toString().trim().trimEnd('/')
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    url = "http://$url"
                }
                prefs.edit().putString("server_url", url).apply()
                webView.loadUrl(url)
            }
            .setNegativeButton("Exit") { _, _ -> finish() }
            .show()
    }
}
