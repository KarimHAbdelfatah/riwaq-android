package eu.kanade.tachiyomi.ui.islam

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.getSystemService
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.data.islam.HijriDate
import eu.kanade.tachiyomi.data.islam.IslamStore
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val PHRASES = listOf("سُبْحَانَ اللَّهِ", "الْحَمْدُ لِلَّهِ", "اللَّهُ أَكْبَرُ", "لَا إِلَهَ إِلَّا اللَّهُ", "أَسْتَغْفِرُ اللَّهَ")

@Composable
fun TasbihScreen(store: IslamStore, onBack: () -> Unit) {
    val phrase by store.tasbihPhrase.changes().collectAsState(store.tasbihPhrase.get())
    val total by store.tasbihTotal.changes().collectAsState(store.tasbihTotal.get())
    var count by rememberSaveable { mutableIntStateOf(0) }
    var target by rememberSaveable { mutableIntStateOf(33) }
    val haptics = LocalHapticFeedback.current
    IslamScaffold(title = stringResource(MR.strings.riwaq_tasbih), onBack = onBack) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PHRASES.forEachIndexed { index, text ->
                    FilterChip(
                        selected = index == phrase,
                        onClick = {
                            store.tasbihPhrase.set(index)
                            count = 0
                        },
                        label = { Text(text) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(33, 34, 100).forEach { FilterChip(selected = it == target, onClick = { target = it }, label = { Text(it.toString()) }) }
            }
            Text(PHRASES.getOrElse(phrase) { PHRASES[0] }, fontSize = 32.sp, lineHeight = 56.sp, textAlign = TextAlign.Center)
            Surface(
                onClick = {
                    count++
                    store.tasbihTotal.set(total + 1)
                    haptics.performHapticFeedback(if (count % target == 0) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove)
                },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(240.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    // Shows the target itself before the next round begins
                    val shown = if (count == 0) 0 else (count - 1) % target + 1
                    Text(shown.toString(), fontSize = 72.sp, lineHeight = 80.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(MR.strings.riwaq_tasbih_rounds, count / target), style = MaterialTheme.typography.bodyLarge)
                }
            }
            TextButton(onClick = { count = 0 }) { Text(stringResource(MR.strings.action_reset)) }
            Text(stringResource(MR.strings.riwaq_tasbih_total, total), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun QiblaScreen(store: IslamStore, onBack: () -> Unit, onChoosePlace: () -> Unit) {
    val calculator = remember { store.calculator() }
    IslamScaffold(title = stringResource(MR.strings.riwaq_qibla), onBack = onBack) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            if (calculator == null) {
                Text(stringResource(MR.strings.riwaq_prayer_no_place), style = MaterialTheme.typography.bodyLarge)
                Button(onClick = onChoosePlace) { Text(stringResource(MR.strings.riwaq_prayer_choose_place)) }
                return@Column
            }
            val qibla = calculator.qibla.toFloat()
            val heading = rememberHeading(calculator.place.latitude, calculator.place.longitude)
            val turn = heading?.let { ((qibla - it + 540) % 360) - 180 }
            val facing = turn != null && abs(turn) < 4
            val haptics = LocalHapticFeedback.current
            LaunchedEffect(facing) { if (facing) haptics.performHapticFeedback(HapticFeedbackType.LongPress) }

            Text(calculator.place.name, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(MR.strings.riwaq_qibla_angle, qibla.roundToInt()), style = MaterialTheme.typography.headlineMedium)
            val ring = if (facing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
            val arrow = MaterialTheme.colorScheme.primary
            val north = MaterialTheme.colorScheme.error
            Canvas(modifier = Modifier.size(280.dp)) {
                drawCircle(ring, style = Stroke(if (facing) 14f else 6f))
                // Without a compass, the top of the screen stands for north
                val base = -(heading ?: 0f)
                rotate(base) { drawCircle(north, radius = 14f, center = Offset(center.x, 34f)) }
                rotate(base + qibla) {
                    val path = Path().apply {
                        moveTo(center.x, size.height * 0.14f)
                        lineTo(center.x + size.width * 0.11f, size.height * 0.56f)
                        lineTo(center.x, size.height * 0.48f)
                        lineTo(center.x - size.width * 0.11f, size.height * 0.56f)
                        close()
                    }
                    drawPath(path, arrow)
                }
            }
            Text(
                stringResource(
                    when {
                        heading == null -> MR.strings.riwaq_qibla_no_compass
                        facing -> MR.strings.riwaq_qibla_facing
                        else -> MR.strings.riwaq_qibla_turn
                    },
                ),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Text(stringResource(MR.strings.riwaq_qibla_info), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        }
    }
}

/** Direction of the top of the phone from true north, or null without a compass. */
@Composable
private fun rememberHeading(latitude: Double, longitude: Double): Float? {
    val context = LocalContext.current
    var heading by remember { mutableStateOf<Float?>(null) }
    DisposableEffect(Unit) {
        val manager = context.getSystemService<SensorManager>()
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val declination = GeomagneticField(latitude.toFloat(), longitude.toFloat(), 0f, System.currentTimeMillis()).declination
        val listener = object : SensorEventListener {
            private val matrix = FloatArray(9)
            private val angles = FloatArray(3)
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                SensorManager.getOrientation(matrix, angles)
                val next = (Math.toDegrees(angles[0].toDouble()).toFloat() + declination + 360) % 360
                // Calms the needle, the short way around the circle
                val old = heading ?: next
                heading = (old + (((next - old + 540) % 360) - 180) * 0.2f + 360) % 360
            }
            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        if (sensor != null) manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { manager?.unregisterListener(listener) }
    }
    return heading
}

private val HijriDate.Event.label: StringResource
    get() = when (this) {
        HijriDate.Event.NEW_YEAR -> MR.strings.riwaq_event_new_year
        HijriDate.Event.ASHURA -> MR.strings.riwaq_event_ashura
        HijriDate.Event.RAMADAN -> MR.strings.riwaq_event_ramadan
        HijriDate.Event.EID_FITR -> MR.strings.riwaq_event_fitr
        HijriDate.Event.ARAFAH -> MR.strings.riwaq_event_arafah
        HijriDate.Event.EID_ADHA -> MR.strings.riwaq_event_adha
    }

@Composable
fun HijriScreen(store: IslamStore, onBack: () -> Unit) {
    val offset by store.hijriOffset.changes().collectAsState(store.hijriOffset.get())
    val today = remember { LocalDate.now() }
    val now = HijriDate.of(today, offset)
    // Months from now
    var shift by rememberSaveable { mutableIntStateOf(0) }
    val index = now.year * 12 + now.month - 1 + shift
    val year = index / 12
    val month = index % 12 + 1
    val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault())
    IslamScaffold(title = stringResource(MR.strings.riwaq_hijri), onBack = onBack) { padding ->
        LazyColumn(contentPadding = padding, modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(hijriText(now), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 8.dp))
                Text(today.format(format), style = MaterialTheme.typography.bodyLarge)
            }
            item {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { shift-- }) { Text(stringResource(MR.strings.riwaq_previous)) }
                    Text("${hijriMonth(month)} ${String.format(Locale.getDefault(), "%d", year)}", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { shift++ }) { Text(stringResource(MR.strings.riwaq_next)) }
                }
            }
            item {
                val first = HijriDate.toGregorian(HijriDate(year, month, 1), offset)
                val blanks = first.dayOfWeek.value - 1
                val days = HijriDate.daysInMonth(year, month)
                val names = (0L..6L).map { LocalDate.of(2024, 1, 1).plusDays(it).format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())) }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row { names.forEach { Text(it, modifier = Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium) } }
                    (0 until blanks + days).chunked(7).forEach { week ->
                        Row {
                            repeat(7) { column ->
                                val day = (week.getOrNull(column) ?: -1) - blanks + 1
                                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                    if (day in 1..days) {
                                        val isToday = shift == 0 && day == now.day
                                        val event = HijriDate.Event.entries.any { it.month == month && it.day == day }
                                        Surface(
                                            shape = MaterialTheme.shapes.medium,
                                            color = when {
                                                isToday -> MaterialTheme.colorScheme.primary
                                                event -> MaterialTheme.colorScheme.tertiaryContainer
                                                else -> MaterialTheme.colorScheme.surface
                                            },
                                        ) {
                                            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(String.format(Locale.getDefault(), "%d", day), style = MaterialTheme.typography.titleMedium)
                                                Text(String.format(Locale.getDefault(), "%d", first.plusDays(day - 1L).dayOfMonth), style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            items(HijriDate.upcoming(today, offset)) { (event, date, days) ->
                HorizontalDivider()
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(event.label), style = MaterialTheme.typography.titleMedium)
                        Text(date.format(format), style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(stringResource(MR.strings.riwaq_event_days, days), color = MaterialTheme.colorScheme.primary)
                }
            }
            item {
                HorizontalDivider()
                Text(stringResource(MR.strings.riwaq_hijri_info), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp))
                Row(modifier = Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (-2..2).forEach { value ->
                        FilterChip(selected = value == offset, onClick = { store.hijriOffset.set(value) }, label = { Text(if (value > 0) "+$value" else "$value") })
                    }
                }
            }
        }
    }
}

@Composable
fun ZakatScreen(onBack: () -> Unit) {
    var goldPrice by rememberSaveable { mutableStateOf("") }
    var cash by rememberSaveable { mutableStateOf("") }
    var gold by rememberSaveable { mutableStateOf("") }
    var trade by rememberSaveable { mutableStateOf("") }
    var debts by rememberSaveable { mutableStateOf("") }
    fun number(text: String) = text.replace(',', '.').toDoubleOrNull() ?: 0.0
    val price = number(goldPrice)
    val wealth = number(cash) + number(gold) * price + number(trade) - number(debts)
    val nisab = NISAB_GRAMS * price
    IslamScaffold(title = stringResource(MR.strings.riwaq_zakat), onBack = onBack) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            @Composable
            fun Field(label: StringResource, value: String, onChange: (String) -> Unit) = OutlinedTextField(
                value = value,
                onValueChange = onChange,
                label = { Text(stringResource(label)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Field(MR.strings.riwaq_zakat_price, goldPrice) { goldPrice = it }
            Field(MR.strings.riwaq_zakat_cash, cash) { cash = it }
            Field(MR.strings.riwaq_zakat_gold, gold) { gold = it }
            Field(MR.strings.riwaq_zakat_trade, trade) { trade = it }
            Field(MR.strings.riwaq_zakat_debts, debts) { debts = it }
            if (price > 0) {
                fun money(value: Double) = String.format(Locale.getDefault(), "%,.2f", value)
                Text(stringResource(MR.strings.riwaq_zakat_nisab, money(nisab)), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(MR.strings.riwaq_zakat_wealth, money(wealth)), style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (wealth >= nisab) stringResource(MR.strings.riwaq_zakat_due, money(wealth * ZAKAT_SHARE)) else stringResource(MR.strings.riwaq_zakat_none),
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
            Text(stringResource(MR.strings.riwaq_zakat_info), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private const val NISAB_GRAMS = 85.0
private const val ZAKAT_SHARE = 0.025
