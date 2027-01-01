package eu.kanade.tachiyomi.ui.islam

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import eu.kanade.presentation.components.AppBar
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity
import eu.kanade.tachiyomi.util.view.setComposeContent
import mihon.app.di.appGraph
import tachiyomi.presentation.core.components.material.Scaffold

class IslamActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val store = appGraph.islamStore
        val chapter = intent.getStringExtra(EXTRA_CHAPTER)
        val start = intent.getStringExtra(EXTRA_PAGE)
        setComposeContent {
            // Names of the open pages, the last one is on the screen
            var pages by rememberSaveable {
                mutableStateOf(listOfNotNull(HOME, start, chapter?.let { AZKAR_CHAPTER + it }))
            }
            val open: (String) -> Unit = { pages = pages + it }
            val back: () -> Unit = { if (pages.size > 1) pages = pages.dropLast(1) else finish() }
            BackHandler(onBack = back)

            val page = pages.last()
            when {
                page == PRAYER_SETTINGS -> PrayerSettingsScreen(store, back)
                page == AZKAR -> AzkarListScreen(store, back) { open(AZKAR_CHAPTER + it) }
                page.startsWith(AZKAR_CHAPTER) -> AzkarChapterScreen(store, page.removePrefix(AZKAR_CHAPTER), back)
                page == TASBIH -> TasbihScreen(store, back)
                page == QIBLA -> QiblaScreen(store, back) { open(PRAYER_SETTINGS) }
                page == CALENDAR -> HijriScreen(store, back)
                page == NAMES -> NamesScreen(store, back)
                page == ZAKAT -> ZakatScreen(back)
                else -> IslamHomeScreen(store, back, open)
            }
        }
    }

    companion object {
        private const val EXTRA_CHAPTER = "chapter"
        private const val EXTRA_PAGE = "page"

        const val HOME = "home"
        const val PRAYER_SETTINGS = "prayer"
        const val AZKAR = "azkar"
        const val AZKAR_CHAPTER = "azkar:"
        const val TASBIH = "tasbih"
        const val QIBLA = "qibla"
        const val CALENDAR = "calendar"
        const val NAMES = "names"
        const val ZAKAT = "zakat"

        fun newIntent(context: Context, chapter: String? = null) =
            Intent(context, IslamActivity::class.java).putExtra(EXTRA_CHAPTER, chapter)
    }
}

@Composable
fun IslamScaffold(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(title = title, navigateUp = onBack, actions = actions, scrollBehavior = scrollBehavior)
        },
        content = content,
    )
}
