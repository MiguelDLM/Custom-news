package com.museovirtualnacional.strogoff.domain.recommendation

import com.museovirtualnacional.strogoff.data.local.entity.ArticleEntity
import com.museovirtualnacional.strogoff.data.local.entity.ExplicitRuleEntity
import com.museovirtualnacional.strogoff.data.local.entity.FeedEntity
import com.museovirtualnacional.strogoff.data.local.entity.InteractionEventEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InterestProfileAnalyticsTest {

    @Test
    fun `builds multivariate category radar, sources, topics and country signals`() {
        val feeds = mapOf(
            1 to FeedEntity(id = 1, title = "La Jornada", url = "https://jornada.test", categories = listOf("Politics"), country = "MX"),
            2 to FeedEntity(id = 2, title = "El País", url = "https://elpais.test", categories = listOf("Science"), country = "ES")
        )
        val articles = mapOf(
            10L to ArticleEntity(id = 10L, feedId = 1, title = "Economía nacional crece", link = "https://jornada.test/1", description = null, imageUrl = null, pubDate = "", pubDateMillis = 1000L, category = "Economy"),
            11L to ArticleEntity(id = 11L, feedId = 1, title = "Política exterior clave", link = "https://jornada.test/2", description = null, imageUrl = null, pubDate = "", pubDateMillis = 2000L, category = "Politics"),
            12L to ArticleEntity(id = 12L, feedId = 2, title = "Nuevo hallazgo paleontología", link = "https://elpais.test/1", description = null, imageUrl = null, pubDate = "", pubDateMillis = 3000L, category = "Science")
        )
        val events = listOf(
            InteractionEventEntity(articleId = 10L, feedId = 1, eventType = "READ", dwellTimeMs = 45000L),
            InteractionEventEntity(articleId = 11L, feedId = 1, eventType = "SAVE"),
            InteractionEventEntity(articleId = 12L, feedId = 2, eventType = "LIKE"),
            InteractionEventEntity(articleId = 12L, feedId = 2, eventType = "DISLIKE")
        )
        val rules = listOf(
            ExplicitRuleEntity(targetType = "KEYWORD", targetValue = "Fútbol", sentiment = -1)
        )

        val snap = InterestProfileAnalytics.build(
            events = events,
            articlesById = articles,
            feedsById = feeds,
            whitelist = setOf("Paleontología"),
            blacklist = setOf("Farándula"),
            explicitRules = rules
        )

        assertEquals(4, snap.totalSignals)
        assertEquals(3, snap.categoryRadar.size)
        assertEquals(2, snap.sourcesByCategory.size)
        assertTrue(snap.mutedTopics.contains("Fútbol"))
        assertTrue(snap.mutedTopics.contains("Farándula"))
        assertTrue(snap.interestedTopics.isNotEmpty())
        assertEquals(2, snap.countriesBySignal.size)
    }

    @Test
    fun `extractDisplayTopics preserves multi-word entities and drops filler words`() {
        val topics = InterestProfileAnalytics.extractDisplayTopics(
            "Nuevo ataque contra Estados Unidos tras acuerdo con Donald Trump"
        )
        assertTrue(topics.contains("Estados Unidos"))
        assertTrue(topics.contains("Donald Trump"))
        assertTrue(topics.none { it.equals("Estados", ignoreCase = true) })
        assertTrue(topics.none { it.equals("Unidos", ignoreCase = true) })
        assertTrue(topics.none { it.equals("Ataque", ignoreCase = true) })
    }

    @Test
    fun `extractDisplayTopics drops generic Spanish headline verbs and keeps proper nouns`() {
        val topics = InterestProfileAnalytics.extractDisplayTopics(
            "Arremete Cuba y rompe silencio frente a Donald Trump"
        )
        assertTrue(topics.contains("Cuba"))
        assertTrue(topics.contains("Donald Trump"))
        assertTrue(topics.none { it.equals("Arremete", ignoreCase = true) })
        assertTrue(topics.none { it.equals("Rompe", ignoreCase = true) })
    }

    @Test
    fun `StoryClusterEngine collapses repeated weather templates from same feed`() {
        val feeds = mapOf(1 to FeedEntity(id = 1, title = "El Heraldo", url = "https://heraldo.test"))
        val now = System.currentTimeMillis()
        val articles = listOf(
            ArticleEntity(id = 1L, feedId = 1, title = "Clima en Monterrey hoy", link = "https://h/1", description = null, imageUrl = null, pubDate = "", pubDateMillis = now),
            ArticleEntity(id = 2L, feedId = 1, title = "Clima en Guadalajara hoy", link = "https://h/2", description = null, imageUrl = null, pubDate = "", pubDateMillis = now - 1000L),
            ArticleEntity(id = 3L, feedId = 1, title = "Clima en Puebla hoy", link = "https://h/3", description = null, imageUrl = null, pubDate = "", pubDateMillis = now - 2000L)
        )
        val clusters = StoryClusterEngine.clusterArticles(articles, feeds, nowMillis = now)
        assertEquals(1, clusters.size)
    }
}
