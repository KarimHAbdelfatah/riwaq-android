package eu.kanade.tachiyomi.ui.anime

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import androidx.activity.addCallback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity
import eu.kanade.tachiyomi.util.system.openInBrowser
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR

/**
 * Plays an official YouTube video or playlist with YouTube's own embedded player.
 */
class OfficialPlayerActivity : BaseActivity() {

    private lateinit var root: FrameLayout
    private lateinit var webView: WebView
    private lateinit var openButton: Button
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link = intent.getStringExtra(EXTRA_URL).orEmpty()
        val embed = OfficialVideo.embedUrl(link)
        if (embed == null) {
            finish()
            return
        }

        webView = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            keepScreenOn = true
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame) return false
                    if (request.url.scheme == "https") openInBrowser(request.url)
                    return true
                }
            }
            webChromeClient = chromeClient
        }
        openButton = Button(this).apply {
            text = stringResource(MR.strings.riwaq_open_youtube)
            setOnClickListener { openInBrowser(link) }
        }
        root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(webView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(openButton, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END))
        }
        setContentView(root)
        hideSystemBars()

        onBackPressedDispatcher.addCallback(this) {
            if (fullscreenView != null) chromeClient.onHideCustomView() else finish()
        }

        // YouTube only plays in pages that say where they are
        val src = embed.replace("&", "&amp;")
        webView.loadDataWithBaseURL(
            PAGE_ADDRESS,
            """
            <!DOCTYPE html><html><head>
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <meta name="referrer" content="strict-origin-when-cross-origin">
            <style>html,body,iframe{margin:0;width:100%;height:100%;border:0;background:#000;display:block}</style>
            </head><body><iframe src="$src" allow="autoplay; encrypted-media; picture-in-picture; fullscreen"
            referrerpolicy="strict-origin-when-cross-origin" allowfullscreen></iframe></body></html>
            """.trimIndent(),
            "text/html",
            "utf-8",
            null,
        )
    }

    private val chromeClient = object : WebChromeClient() {
        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (fullscreenView != null) {
                callback.onCustomViewHidden()
                return
            }
            fullscreenView = view
            fullscreenCallback = callback
            root.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            hideSystemBars()
        }

        override fun onHideCustomView() {
            val view = fullscreenView ?: return
            root.removeView(view)
            fullscreenView = null
            fullscreenCallback?.onCustomViewHidden()
            fullscreenCallback = null
        }
    }

    override fun onPause() {
        super.onPause()
        if (::webView.isInitialized) webView.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) webView.onResume()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::webView.isInitialized) {
            root.removeAllViews()
            webView.destroy()
        }
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    companion object {
        private const val EXTRA_URL = "url"
        private const val PAGE_ADDRESS = "https://riwaq.karim-habdelfatah.workers.dev/"

        fun newIntent(context: Context, url: String): Intent {
            return Intent(context, OfficialPlayerActivity::class.java).putExtra(EXTRA_URL, url)
        }
    }
}
