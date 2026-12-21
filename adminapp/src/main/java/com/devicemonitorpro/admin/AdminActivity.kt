package com.devicemonitorpro.admin

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader

class AdminActivity : Activity() {
    private var adminWebView: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        try {
            val assetLoader = WebViewAssetLoader.Builder()
                .addPathHandler(
                    "/assets/",
                    WebViewAssetLoader.AssetsPathHandler(applicationContext)
                )
                .build()

            val web = WebView(this)
            adminWebView = web
            web.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
            web.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: android.webkit.WebResourceRequest
                ) = assetLoader.shouldInterceptRequest(request.url)
            }
            web.webChromeClient = WebChromeClient()
            setContentView(web)
            web.loadUrl("https://appassets.androidplatform.net/assets/site/index.html")
        } catch (error: Exception) {
            android.util.Log.e("DeviceMonitorAdmin", "Unable to start admin dashboard", error)
            android.widget.TextView(this).apply {
                text = "Device Monitor Admin could not start. Please reinstall the latest build."
                textSize = 17f
                setPadding(32, 48, 32, 32)
                setTextColor(android.graphics.Color.BLACK)
                setBackgroundColor(android.graphics.Color.WHITE)
                setContentView(this)
            }
        }
    }

    @Deprecated("Deprecated in Android")
    override fun onBackPressed() {
        val web = adminWebView
        if (web?.canGoBack() == true) web.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        adminWebView?.apply {
            stopLoading()
            destroy()
        }
        adminWebView = null
        super.onDestroy()
    }
}
