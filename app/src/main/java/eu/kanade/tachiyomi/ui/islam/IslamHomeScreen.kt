package eu.kanade.tachiyomi.ui.islam

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.data.islam.HijriDate
import eu.kanade.tachiyomi.data.islam.IslamStore
import eu.kanade.tachiyomi.data.islam.Prayer
import eu.kanade.tachiyomi.ui.quran.QuranActivity
import kotlinx.coroutines.delay
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Settings
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import java.util.Locale

val Prayer.label: StringResource
    get() = when (this) {
        Prayer.FAJR -> MR.strings.riwaq_fajr
        Prayer.SUNRISE -> MR.strings.riwaq_sunrise
        Prayer.DHUHR -> MR.strings.riwaq_dhuhr
        Prayer.ASR -> MR.strings.riwaq_asr
        Prayer.MAGHRIB -> MR.strings.riwaq_maghrib
        Prayer.ISHA -> MR.strings.riwaq_isha
    }

@Composable
fun IslamHomeScreen(store: IslamStore, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val offset by store.hijriOffset.changes().collectAsState(store.hijriOffset.get())
    val calculator = remember { store.calculator() }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }

    IslamScaffold(
        title = stringResource(MR.strings.riwaq_islam),
        onBack = onBack,
        actions = {
            IconButton(onClick = { onOpen(IslamActivity.PRAYER_SETTINGS) }) {
                Icon(MaterialSymbols.Rounded.Settings, stringResource(MR.strings.riwaq_prayer_settings))
            }
        },
    ) { padding ->
        LazyColumn(
            contentPadding = padding,
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                val today = LocalDate.now()
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    Text(hijriText(HijriDate.of(today, offset)), style = MaterialTheme.typography.titleLarge)
                    Text(
                        today.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(Locale.getDefault())),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                if (calculator == null) {
                    Card {
                        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(stringResource(MR.strings.riwaq_prayer_no_place), style = MaterialTheme.typography.bodyLarge)
                            Button(onClick = { onOpen(IslamActivity.PRAYER_SETTINGS) }) {
                                Text(stringResource(MR.strings.riwaq_prayer_choose_place))
                            }
                        }
                    }
                } else {
                    val today = LocalDate.now()
                    val next = calculator.next(now, today)
                    val format = DateFormat.getTimeFormat(context)
                    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.large) {
                        Column(modifier = Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(stringResource(next.prayer.label), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                                    Text(calculator.place.name, style = MaterialTheme.typography.bodyMedium)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(format.format(Date(next.time)), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                                    Text(stringResource(MR.strings.riwaq_prayer_in, countdown(next.time - now)), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            calculator.day(today).forEach { (prayer, time) ->
                                val isNext = next.prayer == prayer && next.time == time
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        stringResource(prayer.label),
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (isNext) FontWeight.Bold else null,
                                    )
                                    Text(format.format(Date(time)), style = MaterialTheme.typography.bodyLarge, fontWeight = if (isNext) FontWeight.Bold else null)
                                }
                            }
                        }
                    }
                }
            }
            item {
                TileRow(
                    stringResource(MR.strings.riwaq_quran) to { context.startActivity(QuranActivity.newIntent(context)) },
                    stringResource(MR.strings.riwaq_azkar) to { onOpen(IslamActivity.AZKAR) },
                )
            }
            item {
                TileRow(
                    stringResource(MR.strings.riwaq_azkar_morning) to { onOpen(IslamActivity.AZKAR_CHAPTER + "morning") },
                    stringResource(MR.strings.riwaq_azkar_evening) to { onOpen(IslamActivity.AZKAR_CHAPTER + "evening") },
                )
            }
            item {
                TileRow(
                    stringResource(MR.strings.riwaq_tasbih) to { onOpen(IslamActivity.TASBIH) },
                    stringResource(MR.strings.riwaq_qibla) to { onOpen(IslamActivity.QIBLA) },
                )
            }
            item {
                TileRow(
                    stringResource(MR.strings.riwaq_hijri) to { onOpen(IslamActivity.CALENDAR) },
                    stringResource(MR.strings.riwaq_names) to { onOpen(IslamActivity.NAMES) },
                )
            }
            item {
                TileRow(stringResource(MR.strings.riwaq_zakat) to { onOpen(IslamActivity.ZAKAT) })
            }
        }
    }
}

@Composable
private fun TileRow(vararg tiles: Pair<String, () -> Unit>) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        tiles.forEach { (title, onClick) ->
            Surface(
                onClick = onClick,
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.large,
            ) {
                Text(title, modifier = Modifier.padding(horizontal = 16.dp, vertical = 22.dp), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

private fun countdown(millis: Long): String {
    val seconds = millis / 1000
    return String.format(Locale.getDefault(), "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
}

@Composable
fun hijriText(date: HijriDate): String = stringResource(
    MR.strings.riwaq_hijri_date,
    date.day,
    hijriMonth(date.month),
    String.format(Locale.getDefault(), "%d", date.year),
)

@Composable
fun hijriMonth(month: Int): String = stringResource(MR.strings.riwaq_hijri_months).split('|')[month - 1]
