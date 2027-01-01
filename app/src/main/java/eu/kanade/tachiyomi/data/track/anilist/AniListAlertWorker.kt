package eu.kanade.tachiyomi.data.track.anilist

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import dev.zacsweers.metro.Inject
import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.anime.AnimeLibrary
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.util.system.notify
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import mihon.app.di.AppGraph
import mihon.core.metro.metroGraph
import mihon.graphql.anilist.fragment.AlertEntryFragment
import mihon.graphql.anilist.type.MediaStatus
import mihon.graphql.anilist.type.MediaType
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import java.util.concurrent.TimeUnit

/**
 * Shows a notification when a new episode aired, or when AniList lists more chapters, for a series the user
 * is watching or reading.
 */
class AniListAlertWorker(private val context: Context, workerParams: WorkerParameters) :
    CoroutineWorker(context, workerParams) {

    private val graph: AppGraph = context.metroGraph()

    @Inject lateinit var trackerManager: TrackerManager

    @Inject lateinit var animeLibrary: AnimeLibrary

    @Inject lateinit var preferences: BasePreferences

    override suspend fun doWork(): Result {
        graph.inject(this)
        if (!trackerManager.aniList.isLoggedIn) return Result.success()
        animeLibrary.sendPending()

        val entries = try {
            trackerManager.aniList.getAlerts()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to check AniList for new releases" }
            null
        } ?: return Result.success()

        val known = preferences.aniListAlertState.get()
            .split(",")
            .mapNotNull { part ->
                val (id, count) = part.split(":").takeIf { it.size == 2 } ?: return@mapNotNull null
                (id.toIntOrNull() ?: return@mapNotNull null) to (count.toIntOrNull() ?: return@mapNotNull null)
            }
            .toMap()

        val released = entries.distinctBy { it.media?.id }.mapNotNull { entry ->
            val id = entry.media?.id ?: return@mapNotNull null
            Triple(id, entry, entry.releasedCount() ?: known[id] ?: 0)
        }
        // A series seen for the first time only sets the starting point
        released.forEach { (id, entry, count) ->
            val before = known[id] ?: return@forEach
            if (count > before && count > (entry.progress ?: 0)) show(id, entry, count)
        }
        preferences.aniListAlertState.set(released.joinToString(",") { (id, _, count) -> "$id:$count" })
        return Result.success()
    }

    private fun AlertEntryFragment.releasedCount(): Int? {
        val media = media ?: return null
        return when {
            media.type != MediaType.ANIME -> media.chapters
            media.nextAiringEpisode != null -> media.nextAiringEpisode.episode - 1
            media.status == MediaStatus.FINISHED -> media.episodes
            else -> null
        }
    }

    private fun show(id: Int, entry: AlertEntryFragment, count: Int) {
        val text = if (entry.media?.type == MediaType.ANIME) {
            MR.strings.riwaq_alert_episode
        } else {
            MR.strings.riwaq_alert_chapters
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.INTENT_ANILIST_MEDIA
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.INTENT_ANILIST_MEDIA_ID, id)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // AniList ids are positive, and the app's own notification ids are far above this range
        context.notify(FIRST_NOTIFICATION_ID - id, Notifications.CHANNEL_ANILIST_ALERTS) {
            setSmallIcon(R.drawable.ic_mihon)
            setContentTitle(entry.media?.title?.userPreferred.orEmpty())
            setContentText(context.stringResource(text, count))
            setContentIntent(pendingIntent)
            setAutoCancel(true)
        }
    }

    companion object {
        private const val WORK_NAME = "RiwaqAniListAlerts"
        private const val FIRST_NOTIFICATION_ID = -1_000_000

        fun setupTask(context: Context) {
            val request = PeriodicWorkRequestBuilder<AniListAlertWorker>(2, TimeUnit.HOURS)
                .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
                .build()
            context.workManager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
