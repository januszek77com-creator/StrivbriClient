package com.strivbri.client

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout

/** Okno z panelem botów AFK (strona z lokalnego serwera w Termuxie). */
class BotPanel(private val ctx: Context, private val wm: WindowManager) {
    private var root: LinearLayout? = null

    fun toggle() { if (root == null) open() else close() }

    private fun open() {
        val web = WebView(ctx).apply {
            settings.javaScriptEnabled = true
            webViewClient = object : WebViewClient() {
                // link logowania Microsoft otwieramy w zwykłej przeglądarce
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                    val url = r.url
                    if (url.host == "127.0.0.1") return false
                    if (url.scheme == "https") {
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        close()
                    }
                    return true
                }
                override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                    if (r.isForMainFrame) v.loadData("<h3>Uruchom serwer botów w Termuxie (npm start), potem otwórz panel ponownie.</h3>", "text/html; charset=utf-8", "utf-8")
                }
            }
            loadUrl("http://127.0.0.1:8080/")
        }
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#111418"))
            addView(Button(ctx).apply { text = "Zamknij"; setOnClickListener { close() } })
            addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        val m = ctx.resources.displayMetrics
        // bez FLAG_NOT_FOCUSABLE, żeby działała klawiatura
        val p = WindowManager.LayoutParams(
            (m.widthPixels * 0.7).toInt(), (m.heightPixels * 0.9).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        wm.addView(box, p)
        root = box
    }

    fun close() {
        root?.let { runCatching { wm.removeView(it) } }
        root = null
    }
}
