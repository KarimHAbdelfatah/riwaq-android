package eu.kanade.tachiyomi.ui.quran

import android.content.Intent
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import eu.kanade.tachiyomi.data.quran.Quran
import eu.kanade.tachiyomi.data.quran.QuranStore
import eu.kanade.tachiyomi.util.system.copyToClipboard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.ArrowBack
import mihon.icons.materialsymbols.automirroredrounded.FormatListBulleted
import mihon.icons.materialsymbols.rounded.Bookmark
import mihon.icons.materialsymbols.rounded.Palette
import mihon.icons.materialsymbols.roundedfilled.Bookmark
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen
import kotlin.math.roundToInt

enum class MushafColors(val paper: Color, val ink: Color, val accent: Color, val dark: Boolean) {
    CREAM(Color(0xFFFFF8E7), Color(0xFF1C1710), Color(0xFF8A5A12), false),
    WHITE(Color(0xFFFFFFFF), Color(0xFF111111), Color(0xFF0B6B4F), false),
    NIGHT(Color(0xFF101312), Color(0xFFE9E4D8), Color(0xFFD6B36A), true),
}

@Composable
fun QuranScreen(store: QuranStore, startPage: Int, onClose: () -> Unit) {
    val loaded by produceState<Pair<Quran, Typeface>?>(null) { value = store.load() }
    val (quran, typeface) = loaded ?: return LoadingScreen()

    val lastPage = remember { store.lastPage.get() }
    var index by rememberSaveable { mutableStateOf(lastPage < 0 && startPage == 0) }
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    val pagerState = rememberPagerState(
        initialPage = (if (startPage > 0) startPage - 1 else lastPage).coerceIn(0, quran.pages.lastIndex),
    ) { quran.pages.size }
    val scope = rememberCoroutineScope()
    val open: (Int, Int?) -> Unit = { page, ayah ->
        selected = ayah
        index = false
        scope.launch { pagerState.scrollToPage(page) }
    }

    val appIsLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    if (index) {
        SystemBarIcons(onLight = appIsLight)
        val canGoBack = store.lastPage.get() >= 0
        BackHandler(enabled = canGoBack) { index = false }
        QuranIndex(
            quran = quran,
            store = store,
            font = remember(typeface) { FontFamily(typeface) },
            onBack = { if (canGoBack) index = false else onClose() },
            onOpen = open,
        )
    } else {
        LaunchedEffect(pagerState.settledPage) { store.lastPage.set(pagerState.settledPage) }

        val saved by store.colors.changes().collectAsState(store.colors.get())
        val colors = MushafColors.entries.find { it.name == saved } ?: if (appIsLight) MushafColors.CREAM else MushafColors.NIGHT
        val bookmarks by store.bookmarks.changes().collectAsState(store.bookmarks.get())
        var bars by rememberSaveable { mutableStateOf(true) }
        var sheet by remember { mutableStateOf<Int?>(null) }
        var sliding by remember { mutableStateOf(false) }

        // The bars cover the first and last lines, so they only stay for a moment
        LaunchedEffect(bars, sliding, pagerState.currentPage) {
            if (bars && !sliding) {
                delay(BARS_TIME)
                bars = false
            }
        }
        LaunchedEffect(pagerState.isScrollInProgress) { if (pagerState.isScrollInProgress && !sliding) bars = false }

        SystemBarIcons(onLight = if (bars) appIsLight else !colors.dark)

        Box(modifier = Modifier.fillMaxSize().background(colors.paper)) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, LocalContentColor provides colors.ink) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
                    beyondViewportPageCount = 1,
                    key = { it },
                ) { page ->
                    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
                        val first = quran.firstAyahOfPage(page)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            PageLabel(quran.surahOfPage(page).arabic, colors)
                            PageLabel("الجزء ${quran.juzOfAyah(first).toArabic()}", colors)
                        }
                        MushafPage(
                            quran = quran,
                            typeface = typeface,
                            page = page,
                            colors = colors,
                            selectedAyah = sheet ?: selected,
                            onClick = {
                                bars = !bars
                                selected = null
                            },
                            onLongClick = { sheet = it },
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                        Box(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                            PageLabel((page + 1).toArabic(), colors)
                        }
                    }
                }
            }

            AnimatedVisibility(visible = bars, enter = fadeIn(), exit = fadeOut()) {
                Surface(tonalElevation = 3.dp, shadowElevation = 3.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onClose) {
                            Icon(MaterialSymbols.AutoMirroredRounded.ArrowBack, stringResource(MR.strings.action_bar_up_description))
                        }
                        Text(
                            text = stringResource(MR.strings.riwaq_quran),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f),
                        )
                        val marked = bookmarks.any { quran.ayahs[it.toInt()].page == pagerState.currentPage }
                        IconButton(
                            onClick = {
                                val here = bookmarks.filter { quran.ayahs[it.toInt()].page == pagerState.currentPage }
                                if (here.isEmpty()) {
                                    store.toggleBookmark(quran.firstAyahOfPage(pagerState.currentPage))
                                } else {
                                    here.forEach { store.toggleBookmark(it.toInt()) }
                                }
                            },
                        ) {
                            Icon(
                                if (marked) MaterialSymbols.RoundedFilled.Bookmark else MaterialSymbols.Rounded.Bookmark,
                                stringResource(if (marked) MR.strings.riwaq_quran_unmark else MR.strings.riwaq_quran_mark),
                            )
                        }
                        IconButton(
                            onClick = { store.colors.set(MushafColors.entries[(colors.ordinal + 1) % MushafColors.entries.size].name) },
                        ) {
                            Icon(MaterialSymbols.Rounded.Palette, stringResource(MR.strings.riwaq_quran_colors))
                        }
                        IconButton(onClick = { index = true }) {
                            Icon(MaterialSymbols.AutoMirroredRounded.FormatListBulleted, stringResource(MR.strings.riwaq_quran_index))
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = bars,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                PageSlider(
                    quran = quran,
                    page = pagerState.currentPage,
                    onSlide = { sliding = it },
                    onPage = { open(it, null) },
                )
            }
        }

        sheet?.let { ayah ->
            AyahSheet(
                quran = quran,
                ayah = ayah,
                font = remember(typeface) { FontFamily(typeface) },
                bookmarked = ayah.toString() in bookmarks,
                onBookmark = { store.toggleBookmark(ayah) },
                onDismiss = { sheet = null },
            )
        }
    }
}

/** Keeps the clock and the battery readable on whatever is behind them. */
@Composable
private fun SystemBarIcons(onLight: Boolean) {
    val activity = LocalActivity.current
    LaunchedEffect(onLight) {
        val window = activity?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = onLight
            isAppearanceLightNavigationBars = onLight
        }
    }
}

@Composable
private fun PageLabel(text: String, colors: MushafColors) {
    Text(text = text, color = colors.accent, style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun PageSlider(quran: Quran, page: Int, onSlide: (Boolean) -> Unit, onPage: (Int) -> Unit) {
    Surface(tonalElevation = 3.dp, shadowElevation = 3.dp) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            var dragged by remember { mutableStateOf(false) }
            var value by remember { mutableFloatStateOf(page.toFloat()) }
            LaunchedEffect(page) { if (!dragged) value = page.toFloat() }
            val shown = value.roundToInt()
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(text = stringResource(MR.strings.riwaq_quran_page, shown + 1), style = MaterialTheme.typography.titleMedium)
                Text(text = quran.surahOfPage(shown).arabic, style = MaterialTheme.typography.titleMedium)
            }
            // Page 1 is on the right, like in the book
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Slider(
                    value = value,
                    onValueChange = {
                        dragged = true
                        onSlide(true)
                        value = it
                    },
                    onValueChangeFinished = {
                        dragged = false
                        onSlide(false)
                        onPage(value.roundToInt())
                    },
                    valueRange = 0f..quran.pages.lastIndex.toFloat(),
                )
            }
        }
    }
}

@Composable
private fun AyahSheet(
    quran: Quran,
    ayah: Int,
    font: FontFamily,
    bookmarked: Boolean,
    onBookmark: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val place = quran.ayahs[ayah]
    val text = remember(ayah) { quran.textOf(ayah) }
    val reference = "${quran.surahs[place.surah - 1].arabic}: ${place.number.toArabic()}"
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Text(text = reference, style = MaterialTheme.typography.titleMedium) }
            item { QuranText(text, font, Modifier.fillMaxWidth()) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onBookmark) {
                        Text(stringResource(if (bookmarked) MR.strings.riwaq_quran_unmark else MR.strings.riwaq_quran_mark))
                    }
                    TextButton(onClick = { context.copyToClipboard(reference, "$text [$reference]") }) {
                        Text(stringResource(MR.strings.action_copy_to_clipboard))
                    }
                    TextButton(
                        onClick = {
                            val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "$text [$reference]")
                            context.startActivity(Intent.createChooser(intent, null))
                        },
                    ) {
                        Text(stringResource(MR.strings.action_share))
                    }
                }
            }
        }
    }
}

@Composable
private fun QuranText(text: String, font: FontFamily, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Text(
            text = text,
            modifier = modifier,
            fontFamily = font,
            fontSize = 22.sp,
            lineHeight = 42.sp,
            textAlign = TextAlign.Start,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun QuranIndex(
    quran: Quran,
    store: QuranStore,
    font: FontFamily,
    onBack: () -> Unit,
    onOpen: (Int, Int?) -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    val bookmarks by store.bookmarks.changes().collectAsState(store.bookmarks.get())
    val lastPage = remember { store.lastPage.get() }
    val found by produceState(emptyList<Int>(), query) {
        value = withContext(Dispatchers.Default) { quran.search(query) }
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                IconButton(onClick = onBack) {
                    Icon(MaterialSymbols.AutoMirroredRounded.ArrowBack, stringResource(MR.strings.action_bar_up_description))
                }
                Text(text = stringResource(MR.strings.riwaq_quran), style = MaterialTheme.typography.titleLarge)
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text(stringResource(MR.strings.riwaq_quran_search)) },
                singleLine = true,
            )
            if (query.isBlank()) {
                if (lastPage >= 0) {
                    Button(
                        onClick = { onOpen(lastPage, null) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("${stringResource(MR.strings.action_resume)}: ${stringResource(MR.strings.riwaq_quran_page, lastPage + 1)}")
                            Text(quran.surahOfPage(lastPage).arabic)
                        }
                    }
                }
                PrimaryTabRow(selectedTabIndex = tab) {
                    listOf(MR.strings.riwaq_quran_surahs, MR.strings.riwaq_quran_juz, MR.strings.riwaq_quran_bookmarks).forEachIndexed { i, title ->
                        Tab(selected = tab == i, onClick = { tab = i }, text = { Text(stringResource(title)) })
                    }
                }
            }
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                when {
                    query.isNotBlank() -> {
                        items(quran.searchSurahs(query), key = { "s${it.number}" }) { SurahRow(it) { onOpen(it.page, null) } }
                        item { Text(stringResource(MR.strings.riwaq_quran_found, found.size), modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.titleSmall) }
                        items(found, key = { "a$it" }) { AyahRow(quran, it, font) { onOpen(quran.ayahs[it].page, it) } }
                    }
                    tab == 0 -> {
                        items(quran.surahs, key = { it.number }) { SurahRow(it) { onOpen(it.page, null) } }
                        item {
                            Text(
                                text = stringResource(MR.strings.riwaq_quran_source),
                                modifier = Modifier.padding(16.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    tab == 1 -> items(Quran.JUZ_STARTS.indices.toList(), key = { it }) { juz ->
                        val ayah = Quran.JUZ_STARTS[juz]
                        AyahRow(quran, ayah, font, stringResource(MR.strings.riwaq_quran_juz_number, juz + 1)) { onOpen(quran.ayahs[ayah].page, ayah) }
                    }
                    bookmarks.isEmpty() -> item {
                        Text(stringResource(MR.strings.riwaq_quran_no_bookmarks), modifier = Modifier.padding(24.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                    else -> items(bookmarks.map { it.toInt() }.sorted(), key = { it }) { AyahRow(quran, it, font) { onOpen(quran.ayahs[it].page, it) } }
                }
            }
        }
    }
}

@Composable
private fun SurahRow(surah: Quran.Surah, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(surah.number.toString(), modifier = Modifier.widthIn(min = 30.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Column(modifier = Modifier.weight(1f)) {
            Text(surah.latin, style = MaterialTheme.typography.bodyLarge)
            val place = stringResource(if (surah.makki) MR.strings.riwaq_quran_makki else MR.strings.riwaq_quran_madani)
            Text(
                text = "$place${if (LocalLayoutDirection.current == LayoutDirection.Rtl) "، " else ", "}${stringResource(MR.strings.riwaq_quran_verses, surah.ayahs)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(surah.arabic, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun AyahRow(quran: Quran, ayah: Int, font: FontFamily, title: String? = null, onClick: () -> Unit) {
    val place = quran.ayahs[ayah]
    Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Text(
            text = listOfNotNull(
                title,
                "${quran.surahs[place.surah - 1].arabic}: ${place.number.toArabic()}",
                stringResource(MR.strings.riwaq_quran_page, place.page + 1),
            ).joinToString("، "),
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        QuranText(remember(ayah) { quran.textOf(ayah) }, font, Modifier.fillMaxWidth().padding(horizontal = 16.dp), maxLines = 2)
        HorizontalDivider()
    }
}

private const val BARS_TIME = 3500L

private fun Int.toArabic(): String = toString().map { '\u0660' + (it - '0') }.joinToString("")
