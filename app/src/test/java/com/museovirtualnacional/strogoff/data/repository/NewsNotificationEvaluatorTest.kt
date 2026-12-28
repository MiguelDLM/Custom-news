package com.museovirtualnacional.strogoff.data.repository

import com.museovirtualnacional.strogoff.data.local.entity.ArticleEntity
import com.museovirtualnacional.strogoff.data.local.entity.FeedEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class NewsNotificationEvaluatorTest {

    private val utc = ZoneOffset.UTC

    private fun sampleFeeds(): List<FeedEntity> = listOf(
        FeedEntity(id = 1, title = "Fuente A", url = "https://a.test/rss"),
        FeedEntity(id = 2, title = "Fuente B", url = "https://b.test/rss"),
        FeedEntity(id = 3, title = "Fuente C", url = "https://c.test/rss")
    )

    private fun sampleArticle(
        id: Long,
        feedId: Int,
        title: String,
        link: String,
        pubDateMillis: Long
    ) = ArticleEntity(
        id = id,
        feedId = feedId,
        title = title,
        link = link,
        description = null,
        imageUrl = null,
        pubDate = "",
        pubDateMillis = pubDateMillis
    )

    private fun baseConfig(
        lastMorningDate: String = "",
        lastAlertAtMs: Long = 0L,
        sentKeys: Set<String> = emptySet(),
        whitelist: Set<String> = emptySet()
    ) = NotificationConfigSnapshot(
        morningEnabled = true,
        morningHour = 8,
        viralEnabled = true,
        topicsEnabled = true,
        whitelist = whitelist,
        blacklist = emptySet(),
        lastMorningDate = lastMorningDate,
        lastAlertAtMs = lastAlertAtMs,
        sentKeys = sentKeys
    )

    @Test
    fun `morning digest fires once after morningHour and skips duplicate same day`() {
        val now = ZonedDateTime.of(2026, 12, 28, 8, 30, 0, 0, utc).toInstant().toEpochMilli()
        val articles = listOf(
            sampleArticle(id = 1L, feedId = 1, title = "Descubrimiento científico clave", link = "https://a.test/1", pubDateMillis = now - 3600_000L),
            sampleArticle(id = 2L, feedId = 2, title = "Economía global cierra al alza", link = "https://b.test/2", pubDateMillis = now - 7200_000L)
        )

        val firstPlan = NewsNotificationEvaluator.evaluate(
            articles = articles,
            feeds = sampleFeeds(),
            config = baseConfig(),
            nowMillis = now,
            zoneId = utc
        )
        assertTrue(firstPlan.morningHeadlines.isNotEmpty())
        assertEquals("2026-12-28", firstPlan.morningDateToSave)

        val secondPlanSameDay = NewsNotificationEvaluator.evaluate(
            articles = articles,
            feeds = sampleFeeds(),
            config = baseConfig(lastMorningDate = "2026-12-28"),
            nowMillis = now + 3600_000L,
            zoneId = utc
        )
        assertTrue(secondPlanSameDay.morningHeadlines.isEmpty())
        assertNull(secondPlanSameDay.morningDateToSave)
    }

    @Test
    fun `viral story with 3 sources fires once and respects cooldown`() {
        val now = ZonedDateTime.of(2026, 12, 28, 14, 0, 0, 0, utc).toInstant().toEpochMilli()
        val articles = listOf(
            sampleArticle(id = 1L, feedId = 1, title = "Terremoto fuerte sacude la costa del Pacífico", link = "https://a.test/q", pubDateMillis = now - 1000_000L),
            sampleArticle(id = 2L, feedId = 2, title = "Terremoto fuerte sacude la costa del Pacífico", link = "https://b.test/q", pubDateMillis = now - 900_000L),
            sampleArticle(id = 3L, feedId = 3, title = "Terremoto fuerte sacude la costa del Pacífico", link = "https://c.test/q", pubDateMillis = now - 800_000L)
        )

        val plan = NewsNotificationEvaluator.evaluate(
            articles = articles,
            feeds = sampleFeeds(),
            config = baseConfig(lastMorningDate = "2026-12-28"),
            nowMillis = now,
            zoneId = utc
        )
        assertNotNull(plan.viralAlert)
        assertEquals(3, plan.viralAlert!!.sourceCount)

        // Cooldown blocks immediate second alert
        val blockedByCooldown = NewsNotificationEvaluator.evaluate(
            articles = articles,
            feeds = sampleFeeds(),
            config = baseConfig(
                lastMorningDate = "2026-12-28",
                lastAlertAtMs = now - 30 * 60 * 1000L
            ),
            nowMillis = now,
            zoneId = utc
        )
        assertNull(blockedByCooldown.viralAlert)

        // Already-sent key blocks re-notifying same story even after cooldown
        val blockedByDedup = NewsNotificationEvaluator.evaluate(
            articles = articles,
            feeds = sampleFeeds(),
            config = baseConfig(
                lastMorningDate = "2026-12-28",
                sentKeys = setOf(plan.viralAlert!!.dedupKey)
            ),
            nowMillis = now + NewsNotificationEvaluator.ALERT_COOLDOWN_MS + 1000L,
            zoneId = utc
        )
        assertNull(blockedByDedup.viralAlert)
    }

    @Test
    fun `quiet hours suppress realtime topic and viral alerts`() {
        val night = ZonedDateTime.of(2026, 12, 28, 2, 15, 0, 0, utc).toInstant().toEpochMilli()
        val articles = listOf(
            sampleArticle(id = 1L, feedId = 1, title = "Nuevo avance en paleontología", link = "https://a.test/p", pubDateMillis = night - 600_000L)
        )

        val plan = NewsNotificationEvaluator.evaluate(
            articles = articles,
            feeds = sampleFeeds(),
            config = baseConfig(whitelist = setOf("paleontología")),
            nowMillis = night,
            zoneId = utc
        )
        assertNull(plan.topicAlert)
        assertNull(plan.viralAlert)
    }
}
