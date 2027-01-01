package eu.kanade.tachiyomi.ui.islam

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.data.islam.AzkarChapter
import eu.kanade.tachiyomi.data.islam.DivineName
import eu.kanade.tachiyomi.data.islam.IslamStore
import eu.kanade.tachiyomi.data.quran.Quran
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen

@Composable
private fun isArabic() = LocalConfiguration.current.locales[0].language == "ar"

@Composable
fun AzkarListScreen(store: IslamStore, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val chapters by produceState<List<AzkarChapter>?>(null) { value = store.azkar() }
    var query by rememberSaveable { mutableStateOf("") }
    val arabic = isArabic()
    IslamScaffold(title = stringResource(MR.strings.riwaq_azkar), onBack = onBack) { padding ->
        val all = chapters ?: return@IslamScaffold LoadingScreen()
        val wanted = Quran.simplify(query)
        // The daily ones first: sleep, waking up, and after the prayer
        val shown = (all.take(2) + all.filter { it.id in DAILY } + all.drop(2).filter { it.id !in DAILY }).filter { chapter ->
            wanted.isEmpty() || wanted in Quran.simplify(chapter.arabic) || wanted in Quran.simplify(chapter.english) ||
                chapter.items.any { wanted in Quran.simplify(it.text) }
        }
        LazyColumn(contentPadding = padding) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    placeholder = { Text(stringResource(MR.strings.action_search)) },
                    singleLine = true,
                )
            }
            items(shown, key = { it.id }) { chapter ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { onOpen(chapter.id) }.padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(if (arabic) chapter.arabic else chapter.english, style = MaterialTheme.typography.titleMedium)
                        if (!arabic) Text(chapter.arabic, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(chapter.items.size.toString(), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                }
                HorizontalDivider()
            }
            item {
                Text(stringResource(MR.strings.riwaq_azkar_source), modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private val DAILY = setOf("2", "3", "27")

@Composable
fun AzkarChapterScreen(store: IslamStore, id: String, onBack: () -> Unit) {
    val chapter by produceState<AzkarChapter?>(null, id) { value = store.azkar().find { it.id == id } }
    val size by store.textSize.changes().collectAsState(store.textSize.get())
    val current = chapter
    val title = current?.let { if (isArabic()) it.arabic else it.english }.orEmpty()
    IslamScaffold(
        title = title,
        onBack = onBack,
        actions = {
            TextButton(onClick = { store.textSize.set((size - 2).coerceAtLeast(16)) }) { Text("A−") }
            TextButton(onClick = { store.textSize.set((size + 2).coerceAtMost(44)) }) { Text("A+") }
        },
    ) { padding ->
        val items = current?.items ?: return@IslamScaffold LoadingScreen()
        var done by rememberSaveable(id) { mutableStateOf(List(items.size) { 0 }) }
        val list = rememberLazyListState()
        val scope = rememberCoroutineScope()
        val haptics = LocalHapticFeedback.current
        val finished = items.indices.count { done[it] >= items[it].count }

        LazyColumn(
            state = list,
            contentPadding = padding,
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(items) { index, zikr ->
                val left = (zikr.count - done[index]).coerceAtLeast(0)
                Surface(
                    onClick = {
                        if (left == 0) return@Surface
                        haptics.performHapticFeedback(if (left == 1) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove)
                        done = done.toMutableList().also { it[index]++ }
                        if (left == 1 && index < items.lastIndex) scope.launch { list.animateScrollToItem(index + 1) }
                    },
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.alpha(if (left == 0) 0.45f else 1f),
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                            Text(zikr.text, modifier = Modifier.fillMaxWidth(), fontSize = size.sp, lineHeight = (size * 1.85f).sp)
                            listOf(zikr.virtue, zikr.source).filter { it.isNotBlank() }.forEach {
                                Text(it, modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Text(
                            if (left == 0) stringResource(MR.strings.riwaq_azkar_done) else stringResource(MR.strings.riwaq_azkar_left, left, zikr.count),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            item {
                Column(modifier = Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(progress = { finished.toFloat() / items.size }, modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = {
                        done = List(items.size) { 0 }
                        scope.launch { list.scrollToItem(0) }
                    }) { Text(stringResource(MR.strings.riwaq_azkar_again)) }
                }
            }
        }
    }
}

@Composable
fun NamesScreen(store: IslamStore, onBack: () -> Unit) {
    val names by produceState(emptyList<DivineName>()) { value = store.names() }
    IslamScaffold(title = stringResource(MR.strings.riwaq_names), onBack = onBack) { padding ->
        LazyColumn(contentPadding = padding) {
            itemsIndexed(names) { index, name ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text((index + 1).toString(), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(name.latin, style = MaterialTheme.typography.bodyLarge)
                        Text(name.meaning, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(name.arabic, fontSize = 26.sp, lineHeight = 44.sp)
                }
                HorizontalDivider()
            }
            item { Text(stringResource(MR.strings.riwaq_names_source), modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall) }
        }
    }
}
