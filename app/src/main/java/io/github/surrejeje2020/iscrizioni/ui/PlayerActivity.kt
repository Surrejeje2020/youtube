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
import io.github.surrejeje2020.iscrizioni.R
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
    private lateinit var column: LinearLayout
    private lateinit var webHolder: FrameLayout
    private val chrome = mutableListOf<View>()
    private val dark get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private var nightOverlay: View? = null
    private lateinit var videoId: String
    private var resumeAt = 0L
    // Ultima posizione comunicata dal player (secondi), salvata in History.
    @Volatile private var lastPosition = 0L
    @Volatile private var lastDuration = 0L
    @Volatile private var ended = false
    private val scope = kotlinx.coroutines.MainScope()
    private lateinit var extras: LinearLayout
    private var chapters: List<io.github.surrejeje2020.iscrizioni.data.Chapter> = emptyList()
    private val chapterRows = mutableListOf<TextView>()
    private var currentChapter = -1

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        videoId = intent.getStringExtra(EXTRA_VIDEO_ID)?.takeIf { ID_PATTERN.matches(it) } ?: return finish()
        // Si riparte qualche secondo prima di dove ci si era fermati.
        resumeAt = intent.getLongExtra(EXTRA_RESUME, 0L).let { if (it > 10) it - 5 else 0L }
        // Aperto da una notifica: entra in History come se l'avessi toccato nell'app.
        if (intent.getBooleanExtra(EXTRA_FROM_NOTIFICATION, false)) {
            io.github.surrejeje2020.iscrizioni.data.FeedRepository.get(this).inBackground { setOpened(videoId) }
        }
        // Finché il player è aperto lo schermo non si spegne da solo.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        root = FrameLayout(this)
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
                        Toast.makeText(this@PlayerActivity, "Only the video plays here.", Toast.LENGTH_SHORT).show()
                        return true
                    }
                    return false
                }
            }
            // Il player comunica ogni pochi secondi a che punto è (solo numeri: posizione, durata, finito).
            addJavascriptInterface(ProgressBridge(), "RossTube")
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
        webHolder = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        webHolder.addView(web, FrameLayout.LayoutParams(MATCH, MATCH))
        column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        buildPortraitChrome()
        root.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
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

    /**
     * In verticale (build 36, come nel mock-up): "NOW PLAYING", il video a 16:9, titolo e canale,
     * poi i due pulsanti grandi a pillola. In orizzontale il video occupa tutto lo schermo.
     */
    private fun applyLayout() {
        val portrait = resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        val width = resources.displayMetrics.widthPixels
        webHolder.layoutParams = LinearLayout.LayoutParams(MATCH, if (portrait) width * 9 / 16 else MATCH)
        chrome.forEach { it.visibility = if (portrait) View.VISIBLE else View.GONE }
        root.setBackgroundColor(if (portrait) bg else Color.BLACK)
    }

    private val bg get() = if (dark) 0xFF242424.toInt() else 0xFFFAFAFA.toInt()
    private val fg get() = if (dark) 0xFFF2F0EE.toInt() else 0xFF262626.toInt()
    private val muted get() = if (dark) 0xFFABA7A3.toInt() else 0xFF66615C.toInt()
    private val btn get() = if (dark) 0xFF2F2F2F.toInt() else 0xFFEFEDEA.toInt()
    private val border get() = if (dark) 0xFF4A4542.toInt() else 0xFFD6D1CC.toInt()

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun text(value: String, sizeSp: Float, weight: Int, color: Int, mono: Boolean = false) = TextView(this).apply {
        text = value
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        typeface = resources.getFont(if (mono) R.font.ubuntu_sans_mono else R.font.ubuntu_sans)
        fontVariationSettings = "'wght' $weight"
    }

    private fun buildPortraitChrome() {
        val title = intent.getStringExtra(EXTRA_TITLE)
        val channel = intent.getStringExtra(EXTRA_CHANNEL)
        val published = intent.getLongExtra(EXTRA_PUBLISHED, 0L)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(20), dp(12), dp(12))
            addView(
                android.widget.ImageView(this@PlayerActivity).apply {
                    setImageResource(R.drawable.ic_player_back)
                    imageTintList = android.content.res.ColorStateList.valueOf(fg)
                    scaleType = android.widget.ImageView.ScaleType.CENTER
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(btn) }
                    contentDescription = "Back"
                    setOnClickListener { finish() }
                },
                LinearLayout.LayoutParams(dp(44), dp(44)),
            )
            addView(
                text("NOW PLAYING", 12f, 700, muted, mono = true).apply { letterSpacing = 0.12f },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(10) },
            )
        }
        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), 0)
            if (!title.isNullOrBlank()) {
                addView(text(title, 22f, 800, fg).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END })
            }
            if (!channel.isNullOrBlank()) {
                val ago = if (published > 0) " · " + timeAgo(java.time.Instant.ofEpochMilli(published)) else ""
                // Canale in grassetto e, dopo, quando è uscito in grigio.
                val line = android.text.SpannableString(channel + ago).apply {
                    setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, channel.length, 0)
                    setSpan(android.text.style.ForegroundColorSpan(muted), channel.length, length, 0)
                    setSpan(android.text.style.RelativeSizeSpan(13f / 15f), channel.length, length, 0)
                }
                addView(
                    text("", 15f, 500, fg).apply { setText(line); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END },
                    LinearLayout.LayoutParams(MATCH, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) },
                )
            }
            if (resumeAt > 0) {
                addView(
                    text("Resumed at ${formatDuration(resumeAt)} · Start over", 14f, 700, if (dark) 0xFFF37D4E.toInt() else 0xFFC7431A.toInt()).apply {
                        setPadding(0, dp(10), 0, dp(4))
                        setOnClickListener {
                            web.evaluateJavascript("if (player && player.seekTo) player.seekTo(0, true);", null)
                            visibility = View.GONE
                        }
                    },
                )
            }
            addView(
                bigPill("Listen in YouTube Music", R.drawable.ic_player_music, filled = true) {
                    openInYouTubeMusic(this@PlayerActivity, videoId); finish()
                },
                LinearLayout.LayoutParams(MATCH, dp(56)).apply { topMargin = dp(28) },
            )
            addView(
                bigPill("Night mode", R.drawable.ic_player_moon, filled = false) { startNightMode() },
                LinearLayout.LayoutParams(MATCH, dp(56)).apply { topMargin = dp(12) },
            )
            addView(
                text("With YouTube Premium, YouTube Music keeps playing with the screen locked.", 13f, 400, muted).apply {
                    gravity = Gravity.CENTER
                    setLineSpacing(0f, 1.3f)
                },
                LinearLayout.LayoutParams(MATCH, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(14); marginStart = dp(8); marginEnd = dp(8)
                },
            )
            // Alcuni video YouTube Music non li riproduce ("Song unavailable"): resta l'app YouTube.
            addView(
                text("Not available in YouTube Music? Open in YouTube app", 14f, 700, if (dark) 0xFFF37D4E.toInt() else 0xFFC7431A.toInt()).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(12), 0, dp(12))
                    setOnClickListener { openInYouTube(this@PlayerActivity, videoId); finish() }
                },
                LinearLayout.LayoutParams(MATCH, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) },
            )
        }
        column.addView(header, LinearLayout.LayoutParams(MATCH, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(webHolder, LinearLayout.LayoutParams(MATCH, MATCH))
        // Capitoli e descrizione arrivano dopo, sotto i pulsanti: la parte sotto il video scorre.
        extras = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(32)) }
        details.addView(extras, LinearLayout.LayoutParams(MATCH, ViewGroup.LayoutParams.WRAP_CONTENT))
        val scroll = android.widget.ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(details, ViewGroup.LayoutParams(MATCH, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        column.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        chrome += header
        chrome += scroll
        loadDescription()
    }

    private val accent get() = if (dark) 0xFFF37D4E.toInt() else 0xFFC7431A.toInt()

    /** Scarica la descrizione (1 unità) e mostra capitoli e testo. Senza chiave o rete non mostra nulla. */
    private fun loadDescription() {
        scope.launch {
            val key = io.github.surrejeje2020.iscrizioni.data.SecretStore(this@PlayerActivity)
                .flow(io.github.surrejeje2020.iscrizioni.data.ApiKey.YouTube).first() ?: return@launch
            val description = runCatching {
                io.github.surrejeje2020.iscrizioni.data.YouTubeApi.description(key, videoId)
            }.getOrNull()?.trim().orEmpty()
            if (description.isEmpty() || isFinishing) return@launch
            chapters = io.github.surrejeje2020.iscrizioni.data.Chapters.parse(description)
            if (chapters.isNotEmpty()) showChapters()
            showDescription(description)
        }
    }

    private fun sectionTitle(label: String) = text(label, 12f, 700, muted, mono = true).apply {
        letterSpacing = 0.12f
        setPadding(0, dp(28), 0, dp(8))
    }

    private fun showChapters() {
        extras.addView(sectionTitle("CHAPTERS · ${chapters.size}"))
        chapters.forEach { ch ->
            val row = text("", 15f, 500, fg).apply {
                val time = formatDuration(ch.startSeconds)
                setText(android.text.SpannableString("$time   ${ch.title}").apply {
                    setSpan(android.text.style.ForegroundColorSpan(accent), 0, time.length, 0)
                    setSpan(android.text.style.TypefaceSpan(resources.getFont(R.font.ubuntu_sans_mono)), 0, time.length, 0)
                })
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setOnClickListener {
                    web.evaluateJavascript("if (player && player.seekTo) { player.seekTo(${ch.startSeconds}, true); player.playVideo(); }", null)
                }
            }
            chapterRows += row
            extras.addView(row, LinearLayout.LayoutParams(MATCH, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        highlightChapter(lastPosition)
    }

    /** Il capitolo in corso ha lo sfondo arancione tenue. */
    private fun highlightChapter(seconds: Long) {
        if (chapters.isEmpty()) return
        val index = chapters.indexOfLast { it.startSeconds <= seconds }.coerceAtLeast(0)
        if (index == currentChapter) return
        currentChapter = index
        chapterRows.forEachIndexed { i, row ->
            row.background = if (i == index) GradientDrawable().apply {
                cornerRadius = dp(10).toFloat(); setColor(0x33E95420)
            } else null
        }
    }

    private fun showDescription(description: String) {
        extras.addView(sectionTitle("DESCRIPTION"))
        val body = text(description, 14f, 400, fg).apply {
            setLineSpacing(0f, 1.3f)
            maxLines = 4
            ellipsize = android.text.TextUtils.TruncateAt.END
            autoLinkMask = android.text.util.Linkify.WEB_URLS
            setLinkTextColor(accent)
            setText(description)
            movementMethod = android.text.method.LinkMovementMethod.getInstance()
        }
        extras.addView(body)
        val toggle = text("Show more", 14f, 700, accent).apply { setPadding(0, dp(10), 0, dp(10)) }
        toggle.setOnClickListener {
            val open = body.maxLines == 4
            body.maxLines = if (open) Int.MAX_VALUE else 4
            body.ellipsize = if (open) null else android.text.TextUtils.TruncateAt.END
            toggle.text = if (open) "Show less" else "Show more"
        }
        extras.addView(toggle)
        // Se la descrizione è corta, "Show more" non serve.
        if (description.lines().size <= 4 && description.length <= 240) toggle.visibility = View.GONE
    }

    /** Pulsante grande a pillola: pieno arancione oppure solo bordo. */
    private fun bigPill(label: String, icon: Int, filled: Boolean, onClick: () -> Unit) = text(label, 16f, 700, if (filled) Color.WHITE else fg).apply {
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            cornerRadius = dp(28).toFloat()
            if (filled) setColor(0xFFE95420.toInt()) else { setColor(Color.TRANSPARENT); setStroke(dp(2), border) }
        }
        val d = getDrawable(icon)!!.mutate().apply { setTint(if (filled) Color.WHITE else fg) }
        setCompoundDrawablesRelativeWithIntrinsicBounds(d, null, null, null)
        compoundDrawablePadding = dp(10)
        // L'icona resta accanto al testo, non sul bordo sinistro.
        post {
            val textWidth = paint.measureText(label) + d.intrinsicWidth + compoundDrawablePadding
            val side = ((width - textWidth) / 2).toInt().coerceAtLeast(dp(16))
            setPadding(side, 0, side, 0)
        }
        setOnClickListener { onClick() }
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
                    text = "Night mode · double-tap to exit"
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

    /** Riceve la posizione dal player; il salvataggio vero avviene nel repository, fuori dall'Activity. */
    private inner class ProgressBridge {
        @android.webkit.JavascriptInterface
        fun progress(seconds: Double, duration: Double, hasEnded: Boolean) {
            if (seconds.isNaN() || duration.isNaN() || seconds < 0 || duration < 0) return
            lastPosition = seconds.toLong()
            lastDuration = duration.toLong()
            if (chapters.isNotEmpty()) runOnUiThread { highlightChapter(lastPosition) }
            if (hasEnded) ended = true
            if (hasEnded) saveProgress()
        }

        @android.webkit.JavascriptInterface
        fun save() = saveProgress()
    }

    private fun saveProgress() {
        if (lastPosition > 0 || ended) {
            io.github.surrejeje2020.iscrizioni.data.FeedRepository.get(this)
                .savePosition(videoId, lastPosition, lastDuration, ended)
        }
    }

    override fun onPause() {
        super.onPause()
        saveProgress()
        web.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::web.isInitialized) web.onResume()
    }

    override fun onDestroy() {
        scope.cancel()
        if (::videoId.isInitialized) saveProgress()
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
            nightOverlay != null -> Toast.makeText(this, "Double-tap to exit night mode.", Toast.LENGTH_SHORT).show()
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
          var player;
          function report(endedNow) {
            if (!player || !player.getCurrentTime || !window.RossTube) return;
            RossTube.progress(player.getCurrentTime() || 0, player.getDuration() || 0, !!endedNow);
          }
          function onYouTubeIframeAPIReady() {
            player = new YT.Player('player', {
              width: '100%', height: '100%', videoId: '$videoId',
              playerVars: { autoplay: 1, playsinline: 1, rel: 0, start: $resumeAt, origin: '$ORIGIN' },
              events: {
                onReady: function (e) { e.target.playVideo(); },
                onStateChange: function (e) {
                  if (e.data === 0) report(true);
                  else if (e.data === 2) { report(false); RossTube.save(); }
                }
              }
            });
            setInterval(function () { report(false); }, 3000);
            setInterval(function () { if (window.RossTube) RossTube.save(); }, 15000);
          }
        </script>
        </body></html>
    """.trimIndent()

    companion object {
        private const val EXTRA_VIDEO_ID = "video_id"
        private const val ORIGIN = "https://io.github.surrejeje2020.iscrizioni"
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private val ID_PATTERN = Regex("[A-Za-z0-9_-]{6,20}")

        private const val EXTRA_TITLE = "title"
        private const val EXTRA_CHANNEL = "channel"
        private const val EXTRA_PUBLISHED = "published"
        private const val EXTRA_RESUME = "resume"

        private const val EXTRA_FROM_NOTIFICATION = "from_notification"

        fun intent(
            context: Context, videoId: String, title: String? = null, channel: String? = null, publishedAt: Long = 0L,
            resumeAt: Long = 0L, fromNotification: Boolean = false,
        ): Intent = Intent(context, PlayerActivity::class.java)
            .putExtra(EXTRA_VIDEO_ID, videoId)
            .putExtra(EXTRA_TITLE, title)
            .putExtra(EXTRA_CHANNEL, channel)
            .putExtra(EXTRA_PUBLISHED, publishedAt)
            .putExtra(EXTRA_RESUME, resumeAt)
            .putExtra(EXTRA_FROM_NOTIFICATION, fromNotification)

        fun start(
            context: Context, videoId: String, title: String? = null, channel: String? = null, publishedAt: Long = 0L,
            resumeAt: Long = 0L,
        ) {
            context.startActivity(intent(context, videoId, title, channel, publishedAt, resumeAt))
        }
    }
}
