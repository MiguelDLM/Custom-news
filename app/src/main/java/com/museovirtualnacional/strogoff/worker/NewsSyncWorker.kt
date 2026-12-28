package com.museovirtualnacional.strogoff.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.museovirtualnacional.strogoff.NewsApplication
import com.museovirtualnacional.strogoff.data.repository.NewsNotificationCoordinator
import com.museovirtualnacional.strogoff.data.repository.SettingsRepository
import com.museovirtualnacional.strogoff.util.NetworkUtils
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

class NewsSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? NewsApplication ?: return Result.failure()
        val settings = app.settingsRepository
        val wifiOnly = settings.notifWifiOnly.first()
        val isWifi = NetworkUtils.isUnmeteredWifi(applicationContext)

        if (wifiOnly && !isWifi) {
            return Result.success()
        }

        val viralEnabled = settings.notifViralEnabled.first()
        val topicsEnabled = settings.notifTopicsEnabled.first()
        if (!viralEnabled && !topicsEnabled) {
            return Result.success()
        }

        return try {
            app.newsRepository.syncFeeds()
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

class MorningDigestWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? NewsApplication ?: return Result.failure()
        val settings = app.settingsRepository
        if (!settings.notifMorningEnabled.first()) {
            return Result.success()
        }

        val wifiOnly = settings.notifWifiOnly.first()
        val isWifi = NetworkUtils.isUnmeteredWifi(applicationContext)

        return try {
            if (isWifi || !wifiOnly) {
                app.newsRepository.syncFeeds()
            }
            // Even on mobile data with wifiOnly=true, still send the digest from
            // already-cached articles using 0 bytes of mobile data.
            NewsNotificationCoordinator.evaluateAndNotify(
                context = applicationContext,
                settingsRepository = settings,
                articleDao = app.database.articleDao(),
                feedDao = app.database.feedDao(),
                allowMorningDigest = true,
                allowRealtimeAlerts = false
            )
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

object NewsNotificationScheduler {
    private const val PERIODIC_SYNC_WORK = "news_periodic_sync"
    private const val MORNING_DIGEST_WORK = "news_morning_digest"

    suspend fun reschedule(context: Context, settingsRepository: SettingsRepository) {
        val wifiOnly = settingsRepository.notifWifiOnly.first()
        val morningEnabled = settingsRepository.notifMorningEnabled.first()
        val morningHour = settingsRepository.notifMorningHour.first()
        val viralEnabled = settingsRepository.notifViralEnabled.first()
        val topicsEnabled = settingsRepository.notifTopicsEnabled.first()

        val workManager = WorkManager.getInstance(context)

        if (viralEnabled || topicsEnabled) {
            val networkType = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            val syncConstraints = Constraints.Builder()
                .setRequiredNetworkType(networkType)
                .setRequiresBatteryNotLow(true)
                .build()

            val syncRequest = PeriodicWorkRequestBuilder<NewsSyncWorker>(2, TimeUnit.HOURS)
                .setConstraints(syncConstraints)
                .build()

            workManager.enqueueUniquePeriodicWork(
                PERIODIC_SYNC_WORK,
                ExistingPeriodicWorkPolicy.UPDATE,
                syncRequest
            )
        } else {
            workManager.cancelUniqueWork(PERIODIC_SYNC_WORK)
        }

        if (morningEnabled) {
            val initialDelayMinutes = computeInitialDelayMinutes(morningHour)
            val digestRequest = PeriodicWorkRequestBuilder<MorningDigestWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(initialDelayMinutes, TimeUnit.MINUTES)
                .build()

            workManager.enqueueUniquePeriodicWork(
                MORNING_DIGEST_WORK,
                ExistingPeriodicWorkPolicy.UPDATE,
                digestRequest
            )
        } else {
            workManager.cancelUniqueWork(MORNING_DIGEST_WORK)
        }
    }

    internal fun computeInitialDelayMinutes(targetHour: Int, now: ZonedDateTime = ZonedDateTime.now()): Long {
        var nextRun = now.withHour(targetHour.coerceIn(6, 12))
            .withMinute(0)
            .withSecond(0)
            .withNano(0)
        if (!nextRun.isAfter(now)) {
            nextRun = nextRun.plusDays(1)
        }
        return Duration.between(now, nextRun).toMinutes().coerceAtLeast(1L)
    }
}
