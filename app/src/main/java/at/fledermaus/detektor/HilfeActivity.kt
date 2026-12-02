package at.fledermaus.detektor

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

/**
 * Anleitung aus assets/hilfe.html. Dieselbe Datei ist auch die Vorlage für den gedruckten
 * Beipackzettel (doku/anleitung.pdf). Kein Internet nötig; Links gehen in den Browser.
 */
class HilfeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val web = WebView(this).apply {
            setBackgroundColor(Color.rgb(11, 15, 42))
            settings.javaScriptEnabled = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                    if (r.url.scheme == "file") return false
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.url.toString())))
                    } catch (_: Exception) {
                    }
                    return true
                }
            }
        }
        // Rahmen hält Abstand zu Status- und Navigationsleiste (WebView selbst tut das nicht)
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(11, 15, 42))
            fitsSystemWindows = true
            addView(web)
        })
        web.loadUrl("file:///android_asset/hilfe.html")
    }
}
