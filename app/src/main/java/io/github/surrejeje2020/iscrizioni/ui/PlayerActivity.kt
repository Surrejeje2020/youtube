package io.github.surrejeje2020.iscrizioni.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.widget.Toast
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Fase 8 (esperimento): il video nel player ufficiale incorporato di YouTube (IFrame Player API),
 * a schermo intero. Nessuna estrazione di flussi: la pagina carica solo il player di YouTube.
 */
class PlayerActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private var fullscreenView: View? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val videoId = intent.getStringExtra(EXTRA_VIDEO_ID)?.takeIf { ID_PATTERN.matches(it) } ?: return finish()

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        web = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            // Il player sta in un iframe di youtube.com: senza cookie di terze parti (spenti di default
            // nelle WebView) YouTube non riconosce il dispositivo e chiede di confermare che non sei un bot.
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                // La pagina non deve mai uscire dal player (per esempio verso la pagina di accesso).
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (request.isForMainFrame) {
                        Toast.makeText(this@PlayerActivity, "Qui si guarda solo il video.", Toast.LENGTH_SHORT).show()
                        return true
                    }
                    return false
                }
            }
            webChromeClient = object : WebChromeClient() {
                // Il tasto "schermo intero" del player.
                override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                    fullscreenView = view
                    root.addView(view, ViewGroup.LayoutParams(MATCH, MATCH))
                }

                override fun onHideCustomView() {
                    fullscreenView?.let { root.removeView(it) }
                    fullscreenView = null
                }
            }
        }
        root.addView(web, ViewGroup.LayoutParams(MATCH, MATCH))
        setContentView(root)

        // YouTube chiede che il player incorporato dichiari da dove viene (Referer):
        // la pagina usa come indirizzo base l'identificativo dell'app.
        web.loadDataWithBaseURL(ORIGIN, playerHtml(videoId), "text/html", "utf-8", null)
    }

    override fun onPause() {
        super.onPause()
        web.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::web.isInitialized) web.onResume()
    }

    override fun onDestroy() {
        if (::web.isInitialized) {
            web.loadUrl("about:blank")
            web.destroy()
        }
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (fullscreenView != null) web.webChromeClient?.onHideCustomView() else super.onBackPressed()
    }

    private fun playerHtml(videoId: String) = """
        <!DOCTYPE html>
        <html><head>
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#player{position:absolute;inset:0;width:100%;height:100%}</style>
        </head><body>
        <div id="player"></div>
        <script>
          var tag = document.createElement('script');
          tag.src = 'https://www.youtube.com/iframe_api';
          document.head.appendChild(tag);
          function onYouTubeIframeAPIReady() {
            new YT.Player('player', {
              width: '100%', height: '100%', videoId: '$videoId',
              playerVars: { autoplay: 1, playsinline: 1, rel: 0, origin: '$ORIGIN' },
              events: { onReady: function (e) { e.target.playVideo(); } }
            });
          }
        </script>
        </body></html>
    """.trimIndent()

    companion object {
        private const val EXTRA_VIDEO_ID = "video_id"
        private const val ORIGIN = "https://io.github.surrejeje2020.iscrizioni"
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private val ID_PATTERN = Regex("[A-Za-z0-9_-]{6,20}")

        fun start(context: Context, videoId: String) {
            context.startActivity(Intent(context, PlayerActivity::class.java).putExtra(EXTRA_VIDEO_ID, videoId))
        }
    }
}
