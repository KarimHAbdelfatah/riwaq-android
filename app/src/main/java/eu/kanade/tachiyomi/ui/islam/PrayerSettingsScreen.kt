package eu.kanade.tachiyomi.ui.islam

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import com.batoulapps.adhan2.CalculationMethod
import eu.kanade.tachiyomi.data.islam.City
import eu.kanade.tachiyomi.data.islam.IslamStore
import eu.kanade.tachiyomi.data.islam.Place
import eu.kanade.tachiyomi.data.islam.Prayer
import eu.kanade.tachiyomi.data.islam.PrayerAlarm
import eu.kanade.tachiyomi.data.islam.PrayerCalculator
import eu.kanade.tachiyomi.data.notification.Notifications
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import java.util.Locale
import kotlin.coroutines.resume

@Composable
fun PrayerSettingsScreen(store: IslamStore, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val place by store.place.changes().collectAsState(store.place.get())
    val method by store.method.changes().collectAsState(store.method.get())
    val hanafi by store.hanafi.changes().collectAsState(store.hanafi.get())
    val alerts by store.alerts.changes().collectAsState(store.alerts.get())
    val reminders by store.azkarReminders.changes().collectAsState(store.azkarReminders.get())
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<City>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val notFound = stringResource(MR.strings.riwaq_prayer_not_found)
    val noLocation = stringResource(MR.strings.riwaq_prayer_no_location)
    val changed = { PrayerAlarm.schedule(context) }

    val askAlerts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val askAlertPermission = {
        if (Build.VERSION.SDK_INT >= 33) askAlerts.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val choose: (Place, String?) -> Unit = { value, country ->
        store.setPlace(value)
        store.method.set(PrayerCalculator.methodFor(country).name)
        found = emptyList()
        query = ""
        message = null
        changed()
        askAlertPermission()
    }
    val locate: () -> Unit = {
        scope.launch {
            busy = true
            val here = currentLocation(context)
            if (here == null) {
                message = noLocation
            } else {
                val cities = store.cities()
                val city = withContext(Dispatchers.IO) {
                    reverse(context, here) ?: City.nearest(cities, here.latitude, here.longitude)
                }
                val name = city?.name ?: "%.2f, %.2f".format(Locale.US, here.latitude, here.longitude)
                choose(Place(here.latitude, here.longitude, name), city?.country)
            }
            busy = false
        }
    }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) locate() else message = noLocation
    }

    IslamScaffold(title = stringResource(MR.strings.riwaq_prayer_settings), onBack = onBack) { padding ->
        LazyColumn(
            contentPadding = padding,
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Title(stringResource(MR.strings.riwaq_prayer_place))
                Text(place.split(',', limit = 3).getOrNull(2) ?: stringResource(MR.strings.riwaq_prayer_no_place), style = MaterialTheme.typography.bodyLarge)
                Button(
                    enabled = !busy,
                    onClick = {
                        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
                        if (granted) locate() else askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                    },
                    modifier = Modifier.padding(vertical = 8.dp),
                ) { Text(stringResource(if (busy) MR.strings.loading else MR.strings.riwaq_prayer_locate)) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text(stringResource(MR.strings.riwaq_prayer_city)) },
                        singleLine = true,
                    )
                    OutlinedButton(
                        enabled = query.isNotBlank() && !busy,
                        onClick = {
                            scope.launch {
                                busy = true
                                val cities = store.cities()
                                found = withContext(Dispatchers.Default) { City.search(cities, query) }
                                    .ifEmpty { withContext(Dispatchers.IO) { search(context, query) } }
                                message = if (found.isEmpty()) notFound else null
                                busy = false
                            }
                        },
                    ) { Text(stringResource(MR.strings.action_search)) }
                }
                message?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
                found.forEach { city ->
                    Text(
                        city.label,
                        modifier = Modifier.fillMaxWidth().clickable { choose(Place(city.latitude, city.longitude, city.name), city.country) }.padding(vertical = 14.dp),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                Text(stringResource(MR.strings.riwaq_prayer_private), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                Title(stringResource(MR.strings.riwaq_prayer_alerts))
                (Prayer.entries - Prayer.SUNRISE).forEach { prayer ->
                    SwitchRow(stringResource(prayer.label), prayer.name in alerts) { on ->
                        store.alerts.set(if (on) alerts + prayer.name else alerts - prayer.name)
                        if (on) askAlertPermission()
                        changed()
                    }
                }
                SwitchRow(stringResource(MR.strings.riwaq_azkar_reminders), reminders) { on ->
                    store.azkarReminders.set(on)
                    if (on) askAlertPermission()
                    changed()
                }
                OutlinedButton(
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                .putExtra(Settings.EXTRA_CHANNEL_ID, Notifications.CHANNEL_PRAYER),
                        )
                    },
                ) { Text(stringResource(MR.strings.riwaq_prayer_sound)) }
                Text(stringResource(MR.strings.riwaq_prayer_sound_info), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                Title(stringResource(MR.strings.riwaq_prayer_method))
                (CalculationMethod.entries - CalculationMethod.OTHER).forEach { entry ->
                    RadioRow(METHOD_NAMES.getValue(entry), method == entry.name) {
                        store.method.set(entry.name)
                        changed()
                    }
                }
                Title(stringResource(MR.strings.riwaq_prayer_asr))
                RadioRow(stringResource(MR.strings.riwaq_prayer_asr_standard), !hanafi) {
                    store.hanafi.set(false)
                    changed()
                }
                RadioRow(stringResource(MR.strings.riwaq_prayer_asr_hanafi), hanafi) {
                    store.hanafi.set(true)
                    changed()
                }
            }
            item {
                Title(stringResource(MR.strings.riwaq_prayer_adjust))
                Text(stringResource(MR.strings.riwaq_prayer_adjust_info), style = MaterialTheme.typography.bodyMedium)
                Prayer.entries.forEach { prayer ->
                    val preference = remember(prayer) { store.minutes(prayer) }
                    val minutes by preference.changes().collectAsState(preference.get())
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(prayer.label), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        TextButton(onClick = {
                            preference.set(minutes - 1)
                            changed()
                        }) { Text("−", style = MaterialTheme.typography.titleLarge) }
                        Text(minutes.toString(), style = MaterialTheme.typography.bodyLarge)
                        TextButton(onClick = {
                            preference.set(minutes + 1)
                            changed()
                        }) { Text("+", style = MaterialTheme.typography.titleLarge) }
                    }
                }
            }
        }
    }
}

private const val RECENT = 6 * 60 * 60 * 1000L

private val METHOD_NAMES = mapOf(
    CalculationMethod.MUSLIM_WORLD_LEAGUE to "Muslim World League, رابطة العالم الإسلامي",
    CalculationMethod.EGYPTIAN to "Egypt, الهيئة المصرية العامة للمساحة",
    CalculationMethod.KARACHI to "Karachi, جامعة العلوم الإسلامية",
    CalculationMethod.UMM_AL_QURA to "Umm al-Qura, أم القرى",
    CalculationMethod.DUBAI to "Dubai, دبي",
    CalculationMethod.MOON_SIGHTING_COMMITTEE to "Moonsighting Committee",
    CalculationMethod.NORTH_AMERICA to "North America (ISNA)",
    CalculationMethod.KUWAIT to "Kuwait, الكويت",
    CalculationMethod.QATAR to "Qatar, قطر",
    CalculationMethod.SINGAPORE to "Singapore, سنغافورة",
    CalculationMethod.TURKEY to "Türkiye, تركيا",
)

@Composable
private fun Title(text: String) {
    Column {
        HorizontalDivider(modifier = Modifier.padding(top = 10.dp))
        Text(text, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun RadioRow(title: String, selected: Boolean, onClick: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Text(title, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun Address.toCity(): City? {
    if (!hasLatitude() || !hasLongitude()) return null
    return City(locality ?: subAdminArea ?: adminArea ?: featureName ?: return null, countryCode ?: return null, latitude, longitude)
}

/** For small places, and names in Arabic. */
@Suppress("DEPRECATION")
private fun search(context: Context, query: String): List<City> =
    runCatching { Geocoder(context).getFromLocationName(query, 5) }.getOrNull().orEmpty().mapNotNull { it.toCity() }

@Suppress("DEPRECATION")
private fun reverse(context: Context, location: Location): City? =
    runCatching { Geocoder(context).getFromLocation(location.latitude, location.longitude, 1) }.getOrNull()?.firstOrNull()?.toCity()

/** The approximate location is enough, prayer times change by seconds within a city. */
@SuppressLint("MissingPermission")
private suspend fun currentLocation(context: Context): Location? {
    val manager = context.getSystemService<LocationManager>() ?: return null
    // A place from the last hours is good enough, and is there at once
    manager.allProviders.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull { it.time }
        ?.takeIf { System.currentTimeMillis() - it.time < RECENT }
        ?.let { return it }
    val providers = manager.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER && it != LocationManager.GPS_PROVIDER }
    for (provider in providers) {
        val location = withTimeoutOrNull(8_000) {
            suspendCancellableCoroutine { continuation ->
                val signal = CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                LocationManagerCompat.getCurrentLocation(manager, provider, signal, ContextCompat.getMainExecutor(context)) {
                    if (continuation.isActive) continuation.resume(it)
                }
            }
        }
        if (location != null) return location
    }
    return manager.allProviders.firstNotNullOfOrNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
}
