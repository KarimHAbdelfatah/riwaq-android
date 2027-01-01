package eu.kanade.tachiyomi.data.islam

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.text.format.DateFormat
import androidx.core.content.getSystemService
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.ui.islam.IslamActivity
import eu.kanade.tachiyomi.ui.islam.label
import eu.kanade.tachiyomi.util.system.notify
import logcat.LogPriority
import mihon.app.di.appGraph
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import java.time.LocalDate
import java.util.Date
import kotlin.time.Duration.Companion.minutes

/** Keeps one alarm set, for the next prayer or azkar reminder. Every alarm sets the one after it. */
class PrayerAlarm : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION) {
            val time = intent.getLongExtra(EXTRA_TIME, 0)
            val kind = intent.getStringExtra(EXTRA_KIND).orEmpty()
            // A phone that was off should not announce an old prayer
            if (System.currentTimeMillis() - time < LATE.inWholeMilliseconds) show(context, kind, time)
        }
        // Also runs after a restart, an update, and a change of the clock or time zone
        schedule(context)
    }

    private fun show(context: Context, kind: String, time: Long) {
        val prayer = Prayer.entries.find { it.name == kind }
        val open = IslamActivity.newIntent(context, chapter = kind.takeIf { prayer == null })
        context.notify(
            if (prayer != null) Notifications.ID_PRAYER else Notifications.ID_AZKAR,
            if (prayer != null) Notifications.CHANNEL_PRAYER else Notifications.CHANNEL_AZKAR,
        ) {
            setSmallIcon(R.drawable.ic_islam)
            if (prayer != null) {
                setContentTitle(context.stringResource(MR.strings.riwaq_prayer_now, context.stringResource(prayer.label)))
                setContentText(DateFormat.getTimeFormat(context).format(Date(time)))
            } else {
                setContentTitle(
                    context.stringResource(if (kind == MORNING) MR.strings.riwaq_azkar_morning else MR.strings.riwaq_azkar_evening),
                )
            }
            setAutoCancel(true)
            setContentIntent(
                PendingIntent.getActivity(context, kind.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
            )
        }
    }

    companion object {
        private const val ACTION = "app.riwaq.PRAYER"
        private const val EXTRA_TIME = "time"
        private const val EXTRA_KIND = "kind"
        const val MORNING = "morning"
        const val EVENING = "evening"
        private val LATE = 20.minutes
        private val AFTER_PRAYER = 30.minutes

        /** Everything that should be announced on [date]. */
        fun events(calculator: PrayerCalculator, date: LocalDate, alerts: Set<String>, azkar: Boolean): List<Pair<String, Long>> {
            val times = calculator.day(date).associate { it.prayer to it.time }
            return buildList {
                times.forEach { (prayer, time) -> if (prayer.name in alerts && prayer != Prayer.SUNRISE) add(prayer.name to time) }
                if (azkar) {
                    add(MORNING to times.getValue(Prayer.FAJR) + AFTER_PRAYER.inWholeMilliseconds)
                    add(EVENING to times.getValue(Prayer.ASR) + AFTER_PRAYER.inWholeMilliseconds)
                }
            }.sortedBy { it.second }
        }

        fun schedule(context: Context) {
            try {
                val store = context.appGraph.islamStore
                val manager = context.getSystemService<AlarmManager>() ?: return
                val calculator = store.calculator()
                val now = System.currentTimeMillis()
                val next = calculator?.let {
                    (0L..2L).firstNotNullOfOrNull { days ->
                        events(it, LocalDate.now().plusDays(days), store.alerts.get(), store.azkarReminders.get())
                            .firstOrNull { (_, time) -> time > now }
                    }
                }
                val intent = Intent(context, PrayerAlarm::class.java).setAction(ACTION)
                    .putExtra(EXTRA_KIND, next?.first)
                    .putExtra(EXTRA_TIME, next?.second ?: 0L)
                val pending = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                if (next == null) return manager.cancel(pending)
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()) {
                    manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.second, pending)
                } else {
                    manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.second, pending)
                }
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Could not set the next prayer alert" }
            }
        }
    }
}
