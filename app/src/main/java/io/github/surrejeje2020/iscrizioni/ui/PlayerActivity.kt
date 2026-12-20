package io.github.surrejeje2020.iscrizioni.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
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
    private lateinit var buttons: LinearLayout
    private var nightOverlay: View? = null
    private lateinit var videoId: String

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        videoId = intent.getStringExtra(EXTRA_VIDEO_ID)?.takeIf { ID_PATTERN.matches(it) } ?: return finish()
        // Finché il player è aperto lo schermo non si spegne da solo.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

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
        root.addView(web, FrameLayout.LayoutParams(MATCH, MATCH))
        buttons = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(pill("Ascolta in YouTube Music") { openInYouTubeMusic(this@PlayerActivity, videoId); finish() })
            addView(pill("Modalità sera") { startNightMode() })
        }
        root.addView(
            buttons,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(72) },
        )
        setContentView(root)
        applyLayout()

        // YouTube chiede che il player incorporato dichiari da dove viene (Referer):
        // la pagina usa come indirizzo base l'identificativo dell'app.
        web.loadDataWithBaseURL(ORIGIN, playerHtml(videoId), "text/html", "utf-8", null)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::web.isInitialized) applyLayout()
    }

    /** In verticale il video sta in alto a 16:9 con i pulsanti sotto; in orizzontale occupa tutto lo schermo. */
    private fun applyLayout() {
        val portrait = resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        val width = resources.displayMetrics.widthPixels
        web.layoutParams = if (portrait) {
            FrameLayout.LayoutParams(MATCH, width * 9 / 16, Gravity.CENTER_VERTICAL)
        } else {
            FrameLayout.LayoutParams(MATCH, MATCH)
        }
        buttons.visibility = if (portrait) View.VISIBLE else View.GONE
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun pill(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setPadding(dp(24), dp(12), dp(24), dp(12))
        background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0x33FFFFFF) }
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(12) }
    }

    /**
     * Modalità sera: luminosità al minimo, un velo scuro sopra il player (che resta visibile)
     * e i tocchi bloccati. Si esce con un doppio tocco.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun startNightMode() {
        if (nightOverlay != null) return
        window.attributes = window.attributes.apply { screenBrightness = 0.01f }
        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                stopNightMode()
                return true
            }
        })
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(0x99000000.toInt())
            isClickable = true
            setOnTouchListener { _, ev -> detector.onTouchEvent(ev); true }
            addView(
                TextView(this@PlayerActivity).apply {
                    text = "Modalità sera · doppio tocco per uscire"
                    setTextColor(0x88FFFFFF.toInt())
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                },
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(48) },
            )
        }
        root.addView(overlay, FrameLayout.LayoutParams(MATCH, MATCH))
        nightOverlay = overlay
    }

    private fun stopNightMode() {
        nightOverlay?.let { root.removeView(it) }
        nightOverlay = null
        window.attributes = window.attributes.apply {
            screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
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
        when {
            // In modalità sera il tasto Indietro non chiude il player per sbaglio.
            nightOverlay != null -> Toast.makeText(this, "Doppio tocco per uscire dalla modalità sera.", Toast.LENGTH_SHORT).show()
            fullscreenView != null -> web.webChromeClient?.onHideCustomView()
            else -> super.onBackPressed()
        }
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
