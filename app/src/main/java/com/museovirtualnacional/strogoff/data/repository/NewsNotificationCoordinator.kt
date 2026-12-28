package com.museovirtualnacional.strogoff.data.repository

import android.content.Context
import android.graphics.Bitmap
import androidx.core.graphics.drawable.toBitmap
import coil.Coil
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.museovirtualnacional.strogoff.data.local.dao.ArticleDao
import com.museovirtualnacional.strogoff.data.local.dao.FeedDao
import com.museovirtualnacional.strogoff.data.local.entity.ArticleEntity
import com.museovirtualnacional.strogoff.data.local.entity.FeedEntity
import com.museovirtualnacional.strogoff.domain.recommendation.StoryCluster
import com.museovirtualnacional.strogoff.domain.recommendation.StoryClusterEngine
import com.museovirtualnacional.strogoff.util.KeywordMatcher
import com.museovirtualnacional.strogoff.util.NetworkUtils
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class NotificationConfigSnapshot(
    val morningEnabled: Boolean,
    val morningHour: Int,
    val viralEnabled: Boolean,
    val topicsEnabled: Boolean,
    val whitelist: Set<String>,
    val blacklist: Set<String>,
    val lastMorningDate: String,
    val lastAlertAtMs: Long,
    val sentKeys: Set<String>
)

data class ViralAlertCandidate(
    val title: String,
    val sourceCount: Int,
    val url: String,
    val imageUrl: String?,
    val topic: String?,
    val dedupKey: String
)

data class TopicAlertCandidate(
    val topic: String,
    val title: String,
    val url: String,
    val imageUrl: String?,
    val dedupKey: String
)

data class NotificationPlan(
    val morningHeadlines: List<Pair<String, String>> = emptyList(),
    val morningImageUrl: String? = null,
    val morningDateToSave: String? = null,
    val viralAlert: ViralAlertCandidate? = null,
    val topicAlert: TopicAlertCandidate? = null
)

object NewsNotificationEvaluator {
    const val ALERT_COOLDOWN_MS = 2 * 60 * 60 * 1000L // 2 hours
    const val VIRAL_MIN_SOURCES = 3
    private const val VIRAL_MAX_AGE_MS = 8 * 60 * 60 * 1000L
    private const val DIGEST_MAX_AGE_MS = 24 * 60 * 60 * 1000L
    private const val TOPIC_MAX_AGE_MS = 12 * 60 * 60 * 1000L

    fun isQuietHours(hourOfDay: Int): Boolean = hourOfDay >= 23 || hourOfDay < 7

    fun evaluate(
        articles: List<ArticleEntity>,
        feeds: List<FeedEntity>,
        config: NotificationConfigSnapshot,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        allowMorningDigest: Boolean = true,
        allowRealtimeAlerts: Boolean = true
    ): NotificationPlan {
        if (articles.isEmpty()) return NotificationPlan()

        val zonedNow = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        val hourOfDay = zonedNow.hour
        val todayStr = zonedNow.toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE)

        val blacklistPatterns = KeywordMatcher.compilePatterns(config.blacklist)
        val whitelistPatterns = KeywordMatcher.compileWithLabels(config.whitelist)

        val visibleArticles = articles.filter { article ->
            !article.isHidden &&
                article.title.isNotBlank() &&
                blacklistPatterns.none { it.containsMatchIn(article.title) }
        }
        if (visibleArticles.isEmpty()) return NotificationPlan()

        val feedsById = feeds.associateBy { it.id }

        // 1. Morning Digest (strictly once per day after morningHour)
        var morningHeadlines: List<Pair<String, String>> = emptyList()
        var morningImageUrl: String? = null
        var morningDateToSave: String? = null
        if (allowMorningDigest &&
            config.morningEnabled &&
            hourOfDay >= config.morningHour &&
            config.lastMorningDate != todayStr
        ) {
            val recentDigestArticles = visibleArticles.filter {
                it.pubDateMillis <= 0L || (nowMillis - it.pubDateMillis) <= DIGEST_MAX_AGE_MS
            }
            if (recentDigestArticles.isNotEmpty()) {
                val clusters = StoryClusterEngine.clusterArticles(
                    articles = recentDigestArticles,
                    feedsById = feedsById,
                    nowMillis = nowMillis
                )
                val prioritized = clusters.sortedByDescending { cluster ->
                    val matchesTopic = whitelistPatterns.any { (_, rx) ->
                        rx.containsMatchIn(cluster.primaryArticle.title)
                    }
                    cluster.topStoryScore + if (matchesTopic) 2.5 else 0.0
                }
                val topClusters = prioritized.take(5)
                morningHeadlines = topClusters
                    .map { it.primaryArticle.title to it.primaryArticle.link }
                morningImageUrl = topClusters
                    .mapNotNull { it.primaryArticle.imageUrl?.takeIf { u -> u.isNotBlank() } }
                    .firstOrNull()
                if (morningHeadlines.isNotEmpty()) {
                    morningDateToSave = todayStr
                }
            }
        }

        // 2. Viral & Topic Alerts (respect quiet hours and cooldown)
        var viralAlert: ViralAlertCandidate? = null
        var topicAlert: TopicAlertCandidate? = null

        val cooldownOk = (nowMillis - config.lastAlertAtMs) >= ALERT_COOLDOWN_MS
        if (allowRealtimeAlerts && !isQuietHours(hourOfDay) && cooldownOk) {
            if (config.viralEnabled) {
                val recentViralCandidates = visibleArticles.filter {
                    it.pubDateMillis <= 0L || (nowMillis - it.pubDateMillis) <= VIRAL_MAX_AGE_MS
                }
                val clusters = StoryClusterEngine.clusterArticles(
                    articles = recentViralCandidates,
                    feedsById = feedsById,
                    nowMillis = nowMillis
                )
                val bestViral: StoryCluster? = clusters.firstOrNull { cluster ->
                    cluster.distinctFeedCount >= VIRAL_MIN_SOURCES &&
                        !config.sentKeys.contains("viral:${cluster.primaryArticle.link}") &&
                        !config.sentKeys.contains("topic:${cluster.primaryArticle.link}")
                }
                if (bestViral != null) {
                    val primary = bestViral.primaryArticle
                    viralAlert = ViralAlertCandidate(
                        title = primary.title,
                        sourceCount = bestViral.distinctFeedCount,
                        url = primary.link,
                        imageUrl = primary.imageUrl?.takeIf { it.isNotBlank() },
                        topic = primary.category.takeIf { it.isNotBlank() && !it.equals("General", ignoreCase = true) },
                        dedupKey = "viral:${primary.link}"
                    )
                }
            }

            // Send at most 1 alert per cycle: if a viral alert was already chosen,
            // wait for next cooldown before firing a topic alert.
            if (viralAlert == null && config.topicsEnabled && whitelistPatterns.isNotEmpty()) {
                val recentTopicCandidates = visibleArticles
                    .filter { it.pubDateMillis <= 0L || (nowMillis - it.pubDateMillis) <= TOPIC_MAX_AGE_MS }
                    .sortedByDescending { it.pubDateMillis }

                for (article in recentTopicCandidates) {
                    val key = "topic:${article.link}"
                    if (config.sentKeys.contains(key) || config.sentKeys.contains("viral:${article.link}")) {
                        continue
                    }
                    val matchedTopic = whitelistPatterns.firstOrNull { (_, rx) ->
                        rx.containsMatchIn(article.title)
                    }?.first
                    if (matchedTopic != null) {
                        topicAlert = TopicAlertCandidate(
                            topic = matchedTopic,
                            title = article.title,
                            url = article.link,
                            imageUrl = article.imageUrl?.takeIf { it.isNotBlank() },
                            dedupKey = key
                        )
                        break
                    }
                }
            }
        }

        return NotificationPlan(
            morningHeadlines = morningHeadlines,
            morningImageUrl = morningImageUrl,
            morningDateToSave = morningDateToSave,
            viralAlert = viralAlert,
            topicAlert = topicAlert
        )
    }
}

object NewsNotificationCoordinator {
    suspend fun evaluateAndNotify(
        context: Context,
        settingsRepository: SettingsRepository,
        articleDao: ArticleDao,
        feedDao: FeedDao,
        allowMorningDigest: Boolean = true,
        allowRealtimeAlerts: Boolean = true
    ) {
        val helper = NotificationHelper(context)
        if (!helper.hasPermission()) return

        val config = NotificationConfigSnapshot(
            morningEnabled = settingsRepository.notifMorningEnabled.first(),
            morningHour = settingsRepository.notifMorningHour.first(),
            viralEnabled = settingsRepository.notifViralEnabled.first(),
            topicsEnabled = settingsRepository.notifTopicsEnabled.first(),
            whitelist = settingsRepository.keywordWhitelist.first(),
            blacklist = settingsRepository.keywordBlacklist.first(),
            lastMorningDate = settingsRepository.notifLastMorningDate.first(),
            lastAlertAtMs = settingsRepository.notifLastAlertAt.first(),
            sentKeys = settingsRepository.notifSentKeys.first()
        )

        val articles = articleDao.getAllArticlesOnce()
        val feeds = feedDao.getAllFeeds().first()
        val now = System.currentTimeMillis()

        val plan = NewsNotificationEvaluator.evaluate(
            articles = articles,
            feeds = feeds,
            config = config,
            nowMillis = now,
            allowMorningDigest = allowMorningDigest,
            allowRealtimeAlerts = allowRealtimeAlerts
        )

        if (plan.morningHeadlines.isNotEmpty() && plan.morningDateToSave != null) {
            val bitmap = loadNotificationBitmap(context, plan.morningImageUrl)
            helper.sendMorningDigest(plan.morningHeadlines, largeIcon = bitmap)
            settingsRepository.setNotifLastMorningDate(plan.morningDateToSave)
        }

        if (plan.viralAlert != null) {
            val bitmap = loadNotificationBitmap(context, plan.viralAlert.imageUrl)
            helper.sendViralNotification(
                title = plan.viralAlert.title,
                sourceCount = plan.viralAlert.sourceCount,
                articleUrl = plan.viralAlert.url,
                largeIcon = bitmap,
                topic = plan.viralAlert.topic
            )
            settingsRepository.recordNotifSentKey(plan.viralAlert.dedupKey)
            settingsRepository.setNotifLastAlertAt(now)
        } else if (plan.topicAlert != null) {
            val bitmap = loadNotificationBitmap(context, plan.topicAlert.imageUrl)
            helper.sendTopicNotification(
                topic = plan.topicAlert.topic,
                title = plan.topicAlert.title,
                articleUrl = plan.topicAlert.url,
                largeIcon = bitmap
            )
            settingsRepository.recordNotifSentKey(plan.topicAlert.dedupKey)
            settingsRepository.setNotifLastAlertAt(now)
        }
    }

    /**
     * Loads a software [Bitmap] for notification large icons while respecting mobile data:
     * on Wi-Fi it can fetch a 320px thumbnail if not already cached; on metered mobile data
     * it only reads from Coil's disk cache (0 network bytes).
     */
    private suspend fun loadNotificationBitmap(context: Context, imageUrl: String?): Bitmap? {
        if (imageUrl.isNullOrBlank()) return null
        return try {
            val isWifi = NetworkUtils.isUnmeteredWifi(context)
            val request = ImageRequest.Builder(context)
                .data(imageUrl)
                .size(320, 320)
                .allowHardware(false)
                .diskCachePolicy(CachePolicy.ENABLED)
                .networkCachePolicy(if (isWifi) CachePolicy.ENABLED else CachePolicy.DISABLED)
                .build()
            val result = Coil.imageLoader(context).execute(request)
            if (result is SuccessResult) {
                result.drawable.toBitmap()
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }
}
