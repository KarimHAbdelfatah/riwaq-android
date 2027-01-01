package eu.kanade.tachiyomi.ui.quran

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.enableEdgeToEdge
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity
import eu.kanade.tachiyomi.util.view.setComposeContent
import mihon.app.di.appGraph

class QuranActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val store = appGraph.quranStore
        setComposeContent {
            QuranScreen(store = store, startPage = intent.getIntExtra(EXTRA_PAGE, 0), onClose = ::finish)
        }
    }

    companion object {
        /** Number of the page to open, from 1. */
        private const val EXTRA_PAGE = "page"

        fun newIntent(context: Context) = Intent(context, QuranActivity::class.java)
    }
}
