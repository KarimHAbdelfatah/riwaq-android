package eu.kanade.tachiyomi.data.updater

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
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.util.system.notify
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import mihon.app.di.AppGraph
import mihon.core.metro.metroGraph
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.release.interactor.GetApplicationRelease
import tachiyomi.i18n.MR
import java.util.concurrent.TimeUnit

/**
 * Looks for a new Riwaq version in the background and shows a notification once per version.
 */
class AppUpdateWorker(private val context: Context, workerParams: WorkerParameters) :
    CoroutineWorker(context, workerParams) {

    private val graph: AppGraph = context.metroGraph()

    @Inject lateinit var updateChecker: AppUpdateChecker

    @Inject lateinit var preferences: BasePreferences

    override suspend fun doWork(): Result {
        graph.inject(this)

        val result = try {
            updateChecker.checkForUpdate()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to check for a new app version" }
            return Result.success()
        }
        if (result !is GetApplicationRelease.Result.NewUpdate) return Result.success()

        val version = result.release.version
        if (version == preferences.skippedAppUpdate.get() || version == preferences.notifiedAppUpdate.get()) {
            return Result.success()
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.INTENT_APP_UPDATE
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        context.notify(Notifications.ID_APP_UPDATE, Notifications.CHANNEL_APP_UPDATE) {
            setSmallIcon(R.drawable.ic_mihon)
            setContentTitle(context.stringResource(MR.strings.riwaq_app_update_title, version))
            setContentText(context.stringResource(MR.strings.riwaq_app_update_text))
            setContentIntent(pendingIntent)
            setAutoCancel(true)
        }
        preferences.notifiedAppUpdate.set(version)
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "RiwaqAppUpdate"

        fun setupTask(context: Context) {
            val request = PeriodicWorkRequestBuilder<AppUpdateWorker>(3, TimeUnit.HOURS)
                .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
                .build()
            context.workManager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
