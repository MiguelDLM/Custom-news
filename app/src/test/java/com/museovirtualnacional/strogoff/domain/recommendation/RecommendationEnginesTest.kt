package com.museovirtualnacional.strogoff.domain.recommendation

import com.museovirtualnacional.strogoff.data.local.entity.ArticleEntity
import com.museovirtualnacional.strogoff.data.local.entity.EditorialLine
import com.museovirtualnacional.strogoff.data.local.entity.ExplicitRuleEntity
import com.museovirtualnacional.strogoff.data.local.entity.FeedEntity
import com.museovirtualnacional.strogoff.data.local.entity.InteractionEventEntity
import com.museovirtualnacional.strogoff.data.local.entity.SearchHistoryEntity
import com.museovirtualnacional.strogoff.data.repository.SuggestedFeed
import com.museovirtualnacional.strogoff.domain.model.Article
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationEnginesTest {

    private val now = 1_750_000_000_000L
    private val oneHourMs = 3_600_000L

    private fun makeFeed(
        id: Int,
        title: String = "Feed $id",
        url: String = "https://feed$id.example.com/rss",
        categories: List<String> = listOf("General"),
        country: String = "MX",
        editorialLine: EditorialLine = EditorialLine.MAINSTREAM
    ) = FeedEntity(
        id = id,
        url = url,
        title = title,
        description = null,
        categories = categories,
        country = country,
        editorialLine = editorialLine
    )

    private fun makeArticle(
        id: Long,
        feedId: Int,
        title: String,
        description: String? = null,
        imageUrl: String? = null,
        pubDateMillis: Long = now - oneHourMs,
        category: String = "General",
        isRead: Boolean = false
    ) = ArticleEntity(
        id = id,
        feedId = feedId,
        title = title,
        link = "https://feed$feedId.example.com/article/$id",
        description = description,
        imageUrl = imageUrl,
        pubDate = null,
        pubDateMillis = pubDateMillis,
        isSaved = false,
        isHidden = false,
        category = category,
        isRead = isRead
    )

    // -------------------------------------------------------------------------
    // 1. TextTokenizer Tests
    // -------------------------------------------------------------------------

    @Test
    fun textTokenizer_stripsHtmlAccentsAndStopwords() {
        val raw = "<p><b>Última hora:</b> La economía y tecnología en México crecen; " +
            "leer más en https://www.ejemplo.com &amp; ver video.</p>"
        val tokens = TextTokenizer.normalizeAndTokenize(raw)

        assertTrue(tokens.contains("ultima"))
        assertTrue(tokens.contains("economia"))
        assertTrue(tokens.contains("tecnologia"))
        assertTrue(tokens.contains("mexico"))
        assertTrue(tokens.contains("crecen"))

        // HTML, stopwords, and boilerplate should be filtered out
        assertFalse(tokens.contains("https"))
        assertFalse(tokens.contains("www"))
        assertFalse(tokens.contains("com"))
        assertFalse(tokens.contains("leer"))
        assertFalse(tokens.contains("mas"))
        assertFalse(tokens.contains("video"))
        assertFalse(tokens.contains("amp"))
    }

    @Test
    fun textTokenizer_extractTopKeywords_prioritizesTitle() {
        val keywords = TextTokenizer.extractTopKeywords(
            title = "Quantum computer breakthrough achieved",
            description = "Scientists report progress in superconductors and optics.",
            maxCount = 3
        )
        assertEquals(3, keywords.size)
        assertTrue(keywords.contains("quantum"))
        assertTrue(keywords.contains("computer"))
    }

    @Test
    fun textTokenizer_cosineAndJaccardSimilarities() {
        val docs = mapOf(
            1L to TextTokenizer.normalizeAndTokenize("NASA launches lunar orbital telescope mission"),
            2L to TextTokenizer.normalizeAndTokenize("NASA lunar orbital telescope launches successfully"),
            3L to TextTokenizer.normalizeAndTokenize("Local bakery wins sourdough championship prize")
        )
        val vectors = TextTokenizer.computeTfIdfVectors(docs)

        val simSameTopic = TextTokenizer.cosineSimilarity(vectors.getValue(1L), vectors.getValue(2L))
        val simDiffTopic = TextTokenizer.cosineSimilarity(vectors.getValue(1L), vectors.getValue(3L))

        assertTrue("Expected high cosine similarity for same topic, got $simSameTopic", simSameTopic > 0.7)
        assertEquals(0.0, simDiffTopic, 1e-6)

        val jaccardSame = TextTokenizer.jaccardSimilarity(
            setOf("nasa", "lunar", "telescope", "mission"),
            setOf("nasa", "lunar", "telescope", "launches")
        )
        assertEquals(0.6, jaccardSame, 1e-6)
    }

    // -------------------------------------------------------------------------
    // 2. StoryClusterEngine Tests
    // -------------------------------------------------------------------------

    @Test
    fun storyClusterEngine_mergesSimilarStoriesAndRanksMultiSourceHigher() {
        val feeds = mapOf(
            1 to makeFeed(1, "El País", country = "ES", editorialLine = EditorialLine.MAINSTREAM),
            2 to makeFeed(2, "Animal Político", country = "MX", editorialLine = EditorialLine.INDEPENDENT),
            3 to makeFeed(3, "Tech Daily", country = "US", editorialLine = EditorialLine.MAINSTREAM)
        )

        val articles = listOf(
            makeArticle(
                id = 10L,
                feedId = 1,
                title = "Banco Central anuncia recorte histórico de tasas de interés",
                description = "El banco central redujo las tasas de interés tras la caída de la inflación.",
                imageUrl = "https://img.example.com/10.jpg",
                pubDateMillis = now - 2 * oneHourMs
            ),
            makeArticle(
                id = 11L,
                feedId = 2,
                title = "Recorte histórico de tasas de interés anunciado por el Banco Central",
                description = "La junta de gobierno aprobó el recorte de tasas ante menor inflación.",
                imageUrl = null,
                pubDateMillis = now - oneHourMs
            ),
            makeArticle(
                id = 12L,
                feedId = 3,
                title = "Mars rover discovers ancient riverbed crystals in crater",
                description = "Planetary geologists analyze mineral formations collected by rover.",
                imageUrl = "https://img.example.com/12.jpg",
                pubDateMillis = now - oneHourMs
            )
        )

        val clusters = StoryClusterEngine.clusterArticles(
            articles = articles,
            feedsById = feeds,
            nowMillis = now
        )

        assertEquals(2, clusters.size)
        // Multi-source cluster with country + editorial diversity should rank first in Top Stories
        val topCluster = clusters.first()
        assertEquals(2, topCluster.distinctFeedCount)
        assertEquals(1, topCluster.relatedArticles.size)
        assertEquals(setOf("ES", "MX"), topCluster.countries)
        assertEquals(setOf(EditorialLine.MAINSTREAM, EditorialLine.INDEPENDENT), topCluster.editorialLines)
        assertTrue(topCluster.topStoryScore > clusters[1].topStoryScore)
    }

    @Test
    fun storyClusterEngine_doesNotMergeOutsideTimeWindow() {
        val feeds = mapOf(
            1 to makeFeed(1),
            2 to makeFeed(2)
        )
        val articles = listOf(
            makeArticle(
                id = 1L,
                feedId = 1,
                title = "Volcano eruption prompts coastal evacuation warning",
                pubDateMillis = now - oneHourMs
            ),
            makeArticle(
                id = 2L,
                feedId = 2,
                title = "Volcano eruption prompts coastal evacuation warning",
                pubDateMillis = now - 72 * oneHourMs // 71 hours earlier (> 48h window)
            )
        )

        val clusters = StoryClusterEngine.clusterArticles(
            articles = articles,
            feedsById = feeds,
            nowMillis = now,
            windowHours = 48L
        )

        assertEquals(2, clusters.size)
    }

    // -------------------------------------------------------------------------
    // 3. UserProfileEngine Tests
    // -------------------------------------------------------------------------

    @Test
    fun userProfileEngine_positiveVsNegativeSignals() {
        val feeds = mapOf(
            1 to makeFeed(1, "Science Weekly", categories = listOf("Science"), country = "US"),
            2 to makeFeed(2, "Celebrity Buzz", categories = listOf("Entertainment"), country = "US")
        )
        val scienceArticle = makeArticle(
            id = 100L,
            feedId = 1,
            title = "Fusion reactor achieves sustained plasma ignition",
            category = "Science"
        )
        val gossipArticle = makeArticle(
            id = 101L,
            feedId = 2,
            title = "Reality star scandal shocks paparazzi fans",
            category = "Entertainment"
        )
        val articlesById = mapOf(100L to scienceArticle, 101L to gossipArticle)

        val events = listOf(
            InteractionEventEntity(
                id = 1,
                articleId = 100L,
                feedId = 1,
                articleLink = scienceArticle.link,
                eventType = "SAVE",
                dwellTimeMs = 0L,
                payload = null,
                timestamp = now - oneHourMs
            ),
            InteractionEventEntity(
                id = 2,
                articleId = 100L,
                feedId = 1,
                articleLink = scienceArticle.link,
                eventType = "READ",
                dwellTimeMs = 45_000L,
                payload = null,
                timestamp = now - oneHourMs
            ),
            InteractionEventEntity(
                id = 3,
                articleId = 101L,
                feedId = 2,
                articleLink = gossipArticle.link,
                eventType = "BOUNCE",
                dwellTimeMs = 2_000L,
                payload = null,
                timestamp = now - oneHourMs
            ),
            InteractionEventEntity(
                id = 4,
                articleId = 101L,
                feedId = 2,
                articleLink = gossipArticle.link,
                eventType = "HIDE",
                dwellTimeMs = 0L,
                payload = null,
                timestamp = now - oneHourMs
            )
        )

        val profile = UserProfileEngine.buildProfile(
            events = events,
            articlesById = articlesById,
            feedsById = feeds,
            searches = emptyList(),
            whitelist = emptySet(),
            blacklist = emptySet(),
            explicitRules = emptyList(),
            nowMillis = now
        )

        assertTrue((profile.termWeights["fusion"] ?: 0.0) > 0.0)
        assertTrue((profile.termWeights["plasma"] ?: 0.0) > 0.0)
        assertTrue((profile.termWeights["paparazzi"] ?: 0.0) < 0.0)
        assertTrue((profile.feedAffinities[1] ?: 0.0) > 0.5)
        assertTrue((profile.feedAffinities[2] ?: 0.0) < -0.5)
        assertTrue(profile.topTopics.contains("fusion"))
        assertEquals(4, profile.totalInteractions)
    }

    @Test
    fun userProfileEngine_greenAlwaysWinsOverRed_andFocusModesFilterCorrectly() {
        val feeds = mapOf(1 to makeFeed(1, "Tech Feed", categories = listOf("Tech")))
        val bothMatched = makeArticle(
            id = 1L,
            feedId = 1,
            title = "OpenAI releases new robotics model despite crypto lawsuit",
            category = "Tech"
        )
        val onlyBlacklisted = makeArticle(
            id = 2L,
            feedId = 1,
            title = "Crypto exchange faces new regulatory lawsuit",
            category = "Tech"
        )
        val unrelated = makeArticle(
            id = 3L,
            feedId = 1,
            title = "Regional gardening club hosts tulip festival",
            category = "Lifestyle"
        )

        val clusters = StoryClusterEngine.clusterArticles(
            articles = listOf(bothMatched, onlyBlacklisted, unrelated),
            feedsById = feeds,
            nowMillis = now
        )

        val profile = UserProfile(
            termWeights = mapOf("robotics" to 0.8, "openai" to 0.6),
            feedAffinities = emptyMap(),
            categoryAffinities = emptyMap(),
            countryDistribution = emptyMap(),
            editorialDistribution = emptyMap(),
            topTopics = listOf("robotics", "openai"),
            totalInteractions = 10
        )

        val rules = listOf(
            ExplicitRuleEntity(
                id = 1,
                targetType = "KEYWORD",
                targetValue = "robotics",
                sentiment = 1,
                updatedAt = now
            ),
            ExplicitRuleEntity(
                id = 2,
                targetType = "KEYWORD",
                targetValue = "crypto",
                sentiment = -1,
                updatedAt = now
            )
        )

        // ALL mode keeps all 3, and green wins for article 1
        val allMode = UserProfileEngine.rankForYou(
            clusters = clusters,
            profile = profile,
            feedsById = feeds,
            whitelist = emptySet(),
            blacklist = emptySet(),
            explicitRules = rules,
            focusMode = FeedFocusMode.ALL,
            nowMillis = now
        )
        assertEquals(3, allMode.size)
        val bothCluster = allMode.first { it.primaryArticle.id == 1L }
        val dislikedCluster = allMode.first { it.primaryArticle.id == 2L }
        assertEquals(RuleState.LIKED, bothCluster.ruleState)
        assertEquals(RuleState.DISLIKED, dislikedCluster.ruleState)
        assertEquals(1L, allMode.first().primaryArticle.id)

        // BALANCED mode excludes DISLIKED (article 2)
        val balancedMode = UserProfileEngine.rankForYou(
            clusters = clusters,
            profile = profile,
            feedsById = feeds,
            whitelist = emptySet(),
            blacklist = emptySet(),
            explicitRules = rules,
            focusMode = FeedFocusMode.BALANCED,
            nowMillis = now
        )
        assertEquals(2, balancedMode.size)
        assertFalse(balancedMode.any { it.primaryArticle.id == 2L })

        // FOCUS mode keeps only LIKED / strong-match (article 1), drops unrelated (article 3)
        val focusMode = UserProfileEngine.rankForYou(
            clusters = clusters,
            profile = profile,
            feedsById = feeds,
            whitelist = emptySet(),
            blacklist = emptySet(),
            explicitRules = rules,
            focusMode = FeedFocusMode.FOCUS,
            nowMillis = now
        )
        assertEquals(1, focusMode.size)
        assertEquals(1L, focusMode.first().primaryArticle.id)
    }

    @Test
    fun userProfileEngine_coldStartIsNeverEmpty_andAntiSaturationInterleavesSources() {
        val feeds = mapOf(
            1 to makeFeed(1, "Source A"),
            2 to makeFeed(2, "Source B")
        )
        // Cold start test
        val coldArticles = listOf(
            makeArticle(1L, 1, "Parliament debates energy reform bill", pubDateMillis = now - oneHourMs),
            makeArticle(2L, 2, "Astronomers spot exoplanet with water vapor", pubDateMillis = now - oneHourMs)
        )
        val coldClusters = StoryClusterEngine.clusterArticles(coldArticles, feeds, nowMillis = now)
        val coldRanked = UserProfileEngine.rankForYou(
            clusters = coldClusters,
            profile = UserProfile.EMPTY,
            feedsById = feeds,
            whitelist = emptySet(),
            blacklist = emptySet(),
            explicitRules = emptyList(),
            focusMode = FeedFocusMode.FOCUS,
            nowMillis = now
        )
        assertEquals(2, coldRanked.size)

        // Anti-saturation test: 3 high-scoring articles from feed 1 + 1 competitive article from feed 2
        val satArticles = listOf(
            makeArticle(10L, 1, "Quantum chip milestone reached in laboratory", pubDateMillis = now - oneHourMs),
            makeArticle(11L, 1, "Quantum encryption protocol tested across fiber", pubDateMillis = now - oneHourMs),
            makeArticle(12L, 1, "Quantum sensors improve medical brain imaging", pubDateMillis = now - oneHourMs),
            makeArticle(13L, 2, "Quantum computing startup raises series funding", pubDateMillis = now - oneHourMs)
        )
        val satClusters = StoryClusterEngine.clusterArticles(satArticles, feeds, nowMillis = now)
        val satProfile = UserProfile(
            termWeights = mapOf("quantum" to 1.0),
            feedAffinities = mapOf(1 to 0.3, 2 to 0.2),
            categoryAffinities = emptyMap(),
            countryDistribution = emptyMap(),
            editorialDistribution = emptyMap(),
            topTopics = listOf("quantum"),
            totalInteractions = 10
        )

        val ranked = UserProfileEngine.rankForYou(
            clusters = satClusters,
            profile = satProfile,
            feedsById = feeds,
            whitelist = emptySet(),
            blacklist = emptySet(),
            explicitRules = emptyList(),
            focusMode = FeedFocusMode.BALANCED,
            nowMillis = now
        )
        // Feed 2 should be pulled into top 3 instead of having 3 consecutive feed-1 items
        val firstThreeFeeds = ranked.take(3).map { it.primaryArticle.feedId }
        assertTrue(
            "Expected anti-saturation to interleave feed 2 into first 3 slots, got $firstThreeFeeds",
            firstThreeFeeds.contains(2)
        )
    }

    // -------------------------------------------------------------------------
    // 4. SourceRecommenderEngine Tests
    // -------------------------------------------------------------------------

    @Test
    fun sourceRecommenderEngine_filtersSubscribedBroken_andAddsPerspectiveDiversity() {
        val subscribed = listOf(
            makeFeed(1, "Subscribed Feed", url = "https://www.subscribed.com/rss/", categories = listOf("Science"), country = "MX")
        )
        val broken = setOf("https://broken.example.com/feed")

        val catalog = listOf(
            SuggestedFeed("http://subscribed.com/rss", "Subscribed Dup", listOf("Science"), "MX"),
            SuggestedFeed("https://broken.example.com/feed", "Broken Feed", listOf("Science"), "MX"),
            SuggestedFeed("https://mx-science.example.com/rss", "Ciencia MX", listOf("Science"), "MX"),
            SuggestedFeed("https://mx-tech.example.com/rss", "Tech MX", listOf("Tech"), "MX"),
            SuggestedFeed("https://mx-sports.example.com/rss", "Deportes MX", listOf("Sports"), "MX"),
            SuggestedFeed("https://es-science.example.com/rss", "Ciencia España", listOf("Science"), "ES"),
            SuggestedFeed("https://us-quantum.example.com/rss", "Quantum Review", listOf("Science"), "US")
        )

        val profile = UserProfile(
            termWeights = mapOf("quantum" to 0.9, "ciencia" to 0.5),
            feedAffinities = mapOf(1 to 0.8),
            categoryAffinities = mapOf("Science" to 0.9),
            countryDistribution = mapOf("MX" to 1.0),
            editorialDistribution = emptyMap(),
            topTopics = listOf("quantum", "ciencia"),
            totalInteractions = 12
        )

        val candidates = SourceRecommenderEngine.selectCandidates(
            allSuggested = catalog,
            subscribedFeeds = subscribed,
            brokenUrls = broken,
            profile = profile,
            maxCandidates = 4
        )

        assertEquals(4, candidates.size)
        assertFalse(candidates.any { it.feed.title == "Subscribed Dup" })
        assertFalse(candidates.any { it.feed.title == "Broken Feed" })
        assertTrue(
            "Expected at least one perspective diversity candidate",
            candidates.any { it.isPerspectiveDiversity && it.feed.country != "MX" }
        )
    }

    @Test
    fun sourceRecommenderEngine_rerankPenalizesRedundantWireFeeds() {
        val originalCandidate = SourceRecommendation(
            feed = SuggestedFeed("https://original.example.com/rss", "Original Science", listOf("Science"), "US"),
            score = 0.6,
            reason = "Matches Science",
            isPerspectiveDiversity = false
        )
        val wireCandidate = SourceRecommendation(
            feed = SuggestedFeed("https://wire.example.com/rss", "Wire Mirror", listOf("Science"), "US"),
            score = 0.6,
            reason = "Matches Science",
            isPerspectiveDiversity = false
        )

        val existingRecent = listOf(
            makeArticle(1L, 1, "Quantum telescope captures distant galaxy collision"),
            makeArticle(2L, 1, "Climate summit agrees on methane reduction targets"),
            makeArticle(3L, 1, "New vaccine trial shows strong immune response")
        )

        val fetchedByUrl = mapOf(
            originalCandidate.feed.url to listOf(
                Article("Quantum entanglement network links three European cities", "https://original.example.com/1", null, null),
                Article("Deep ocean microbes produce unexpected oxygen", "https://original.example.com/2", null, null)
            ),
            wireCandidate.feed.url to listOf(
                Article("Quantum telescope captures distant galaxy collision", "https://wire.example.com/1", null, null),
                Article("Climate summit agrees on methane reduction targets", "https://wire.example.com/2", null, null),
                Article("New vaccine trial shows strong immune response", "https://wire.example.com/3", null, null)
            )
        )

        val profile = UserProfile(
            termWeights = mapOf("quantum" to 0.9, "telescope" to 0.5, "entanglement" to 0.5),
            feedAffinities = emptyMap(),
            categoryAffinities = mapOf("Science" to 0.8),
            countryDistribution = emptyMap(),
            editorialDistribution = emptyMap(),
            topTopics = listOf("quantum"),
            totalInteractions = 8
        )

        val reranked = SourceRecommenderEngine.rerankWithFetchedHeadlines(
            candidates = listOf(wireCandidate, originalCandidate),
            fetchedHeadlinesByUrl = fetchedByUrl,
            existingRecentArticles = existingRecent,
            profile = profile,
            maxResults = 12
        )

        assertEquals(2, reranked.size)
        assertEquals(originalCandidate.feed.url, reranked.first().feed.url)
        assertTrue(reranked.first().score > reranked[1].score * 2.0)
        assertEquals(2, reranked.first().sampleMatchedHeadlines.size)
    }
}
