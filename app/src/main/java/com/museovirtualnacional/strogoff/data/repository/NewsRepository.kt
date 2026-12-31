package com.museovirtualnacional.strogoff.data.repository

import android.app.NotificationChannel
import android.app.NotificationManager
import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.museovirtualnacional.strogoff.R
import com.museovirtualnacional.strogoff.data.local.dao.ArticleDao
import com.museovirtualnacional.strogoff.data.local.dao.ExplicitRuleDao
import com.museovirtualnacional.strogoff.data.local.dao.FeedDao
import com.museovirtualnacional.strogoff.data.local.dao.InteractionEventDao
import com.museovirtualnacional.strogoff.data.local.entity.ArticleEntity
import com.museovirtualnacional.strogoff.data.local.entity.ExplicitRuleEntity
import com.museovirtualnacional.strogoff.data.local.entity.FeedEntity
import com.museovirtualnacional.strogoff.data.local.entity.InteractionEventEntity
import com.museovirtualnacional.strogoff.domain.model.Article
import com.museovirtualnacional.strogoff.domain.recommendation.FeedFocusMode
import com.museovirtualnacional.strogoff.domain.recommendation.InterestProfileAnalytics
import com.museovirtualnacional.strogoff.domain.recommendation.InterestProfileSnapshot
import com.museovirtualnacional.strogoff.domain.recommendation.SourceRecommendation
import com.museovirtualnacional.strogoff.domain.recommendation.SourceRecommenderEngine
import com.museovirtualnacional.strogoff.domain.recommendation.StoryCluster
import com.museovirtualnacional.strogoff.domain.recommendation.StoryClusterEngine
import com.museovirtualnacional.strogoff.domain.recommendation.UserProfile
import com.museovirtualnacional.strogoff.domain.recommendation.UserProfileEngine
import coil.Coil
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.museovirtualnacional.strogoff.util.DateUtils
import com.museovirtualnacional.strogoff.util.KeywordMatcher
import com.museovirtualnacional.strogoff.util.NetworkUtils
import com.museovirtualnacional.strogoff.util.RssParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.museovirtualnacional.strogoff.data.local.dao.SearchHistoryDao
import com.museovirtualnacional.strogoff.data.local.entity.SearchHistoryEntity

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.InputStreamReader

data class SuggestedFeed(
    val url: String,
    val title: String,
    val categories: List<String>,
    val country: String // "MX", "US", "ES"
)

class NewsRepository(
    private val feedDao: FeedDao,
    private val articleDao: ArticleDao,
    private val rssParser: RssParser,
    private val settingsRepository: SettingsRepository,
    private val context: Context,
    private val searchHistoryDao: SearchHistoryDao,
    private val interactionEventDao: InteractionEventDao,
    private val explicitRuleDao: ExplicitRuleDao
) {
    val tabOrder: Flow<List<String>> = settingsRepository.tabOrder
    val hiddenCategories: Flow<Set<String>> = settingsRepository.hiddenCategories
    val feedFocusMode: Flow<FeedFocusMode> = settingsRepository.feedFocusMode.map { FeedFocusMode.fromKey(it) }
    val explicitRules: Flow<List<ExplicitRuleEntity>> = explicitRuleDao.getAllRules()
    
    val allFeeds: Flow<List<FeedEntity>> = feedDao.getAllFeeds()
    val searchHistory: Flow<List<SearchHistoryEntity>> = searchHistoryDao.getRecentSearches()
    val brokenFeeds: Flow<Set<String>> = settingsRepository.brokenFeeds
    val feedspotToken: Flow<String> = settingsRepository.feedspotToken
    val unreadOnly: Flow<Boolean> = settingsRepository.unreadOnly

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var cachedSourceRecommendations: List<SourceRecommendation>? = null

    val savedArticles: StateFlow<List<ArticleEntity>> = articleDao.getSavedArticles()
        .stateIn(repoScope, SharingStarted.WhileSubscribed(60_000L), emptyList())

    suspend fun setFeedFocusMode(mode: FeedFocusMode) {
        settingsRepository.setFeedFocusMode(mode.toKey())
    }

    suspend fun setUnreadOnly(enabled: Boolean) {
        settingsRepository.setUnreadOnly(enabled)
    }

    suspend fun markAllAsRead() = withContext(Dispatchers.IO) {
        articleDao.markAllAsRead()
    }

    suspend fun markCategoryAsRead(category: String) = withContext(Dispatchers.IO) {
        articleDao.markCategoryAsRead(category)
    }

    fun getSavedArticles(): Flow<List<ArticleEntity>> = savedArticles

    suspend fun getArticleByLink(link: String): ArticleEntity? = withContext(Dispatchers.IO) {
        articleDao.getArticleByLink(link)
    }

    suspend fun toggleSaveArticle(articleId: Long, currentlySaved: Boolean) {
        withContext(Dispatchers.IO) {
            val newSaved = !currentlySaved
            articleDao.setSaved(articleId, newSaved)
            val article = articleDao.getAllArticlesOnce().firstOrNull { it.id == articleId }
            interactionEventDao.insertEvent(
                InteractionEventEntity(
                    articleId = articleId,
                    feedId = article?.feedId,
                    articleLink = article?.link,
                    eventType = if (newSaved) "SAVE" else "UNSAVE",
                    payload = article?.title
                )
            )
            cachedSourceRecommendations = null
        }
    }

    suspend fun toggleSaveArticleByLink(link: String): Boolean = withContext(Dispatchers.IO) {
        val article = articleDao.getArticleByLink(link) ?: return@withContext false
        val newSaved = !article.isSaved
        articleDao.setSaved(article.id, newSaved)
        interactionEventDao.insertEvent(
            InteractionEventEntity(
                articleId = article.id,
                feedId = article.feedId,
                articleLink = article.link,
                eventType = if (newSaved) "SAVE" else "UNSAVE",
                payload = article.title
            )
        )
        cachedSourceRecommendations = null
        newSaved
    }

    suspend fun recordArticleOpen(link: String) {
        withContext(Dispatchers.IO) {
            articleDao.markReadByLink(link)
            val article = articleDao.getArticleByLink(link)
            interactionEventDao.insertEvent(
                InteractionEventEntity(
                    articleId = article?.id,
                    feedId = article?.feedId,
                    articleLink = link,
                    eventType = "OPEN",
                    payload = article?.title
                )
            )
        }
    }

    suspend fun recordArticleReadSession(link: String, dwellTimeMs: Long) {
        withContext(Dispatchers.IO) {
            val article = articleDao.getArticleByLink(link)
            val eventType = when {
                dwellTimeMs < 8_000L -> "BOUNCE"
                dwellTimeMs >= 25_000L -> "READ"
                else -> return@withContext
            }
            if (eventType == "READ") {
                articleDao.markReadByLink(link)
            }
            interactionEventDao.insertEvent(
                InteractionEventEntity(
                    articleId = article?.id,
                    feedId = article?.feedId,
                    articleLink = link,
                    eventType = eventType,
                    dwellTimeMs = dwellTimeMs,
                    payload = article?.title
                )
            )
            if (eventType == "READ") {
                cachedSourceRecommendations = null
            }
        }
    }

    suspend fun recordShareArticle(link: String) {
        withContext(Dispatchers.IO) {
            val article = articleDao.getArticleByLink(link)
            interactionEventDao.insertEvent(
                InteractionEventEntity(
                    articleId = article?.id,
                    feedId = article?.feedId,
                    articleLink = link,
                    eventType = "SHARE",
                    payload = article?.title
                )
            )
        }
    }

    suspend fun boostSource(feedId: Int) {
        withContext(Dispatchers.IO) {
            explicitRuleDao.upsertRule(
                ExplicitRuleEntity(targetType = "SOURCE", targetValue = feedId.toString(), sentiment = 1)
            )
            interactionEventDao.insertEvent(
                InteractionEventEntity(feedId = feedId, eventType = "BOOST_SOURCE")
            )
            cachedSourceRecommendations = null
        }
    }

    suspend fun muteSource(feedId: Int) {
        withContext(Dispatchers.IO) {
            explicitRuleDao.upsertRule(
                ExplicitRuleEntity(targetType = "SOURCE", targetValue = feedId.toString(), sentiment = -1)
            )
            interactionEventDao.insertEvent(
                InteractionEventEntity(feedId = feedId, eventType = "MUTE_SOURCE")
            )
            cachedSourceRecommendations = null
        }
    }

    suspend fun boostTopic(keyword: String) {
        val clean = keyword.trim()
        if (clean.isEmpty()) return
        withContext(Dispatchers.IO) {
            explicitRuleDao.upsertRule(
                ExplicitRuleEntity(targetType = "KEYWORD", targetValue = clean, sentiment = 1)
            )
            interactionEventDao.insertEvent(
                InteractionEventEntity(eventType = "BOOST_TOPIC", payload = clean)
            )
            cachedSourceRecommendations = null
        }
    }

    suspend fun muteTopic(keyword: String) {
        val clean = keyword.trim()
        if (clean.isEmpty()) return
        withContext(Dispatchers.IO) {
            explicitRuleDao.upsertRule(
                ExplicitRuleEntity(targetType = "KEYWORD", targetValue = clean, sentiment = -1)
            )
            interactionEventDao.insertEvent(
                InteractionEventEntity(eventType = "MUTE_TOPIC", payload = clean)
            )
            cachedSourceRecommendations = null
        }
    }

    suspend fun likeArticle(article: ArticleEntity) {
        withContext(Dispatchers.IO) {
            interactionEventDao.insertEvent(
                InteractionEventEntity(
                    articleId = article.id,
                    feedId = null,
                    articleLink = article.link,
                    eventType = "LIKE",
                    payload = article.title
                )
            )
            articleDao.markReadByLink(article.link)
            cachedSourceRecommendations = null
        }
    }

    suspend fun dislikeArticle(article: ArticleEntity) {
        withContext(Dispatchers.IO) {
            interactionEventDao.insertEvent(
                InteractionEventEntity(
                    articleId = article.id,
                    feedId = null,
                    articleLink = article.link,
                    eventType = "DISLIKE",
                    payload = article.title
                )
            )
            articleDao.hideArticle(article.id)
            cachedSourceRecommendations = null
        }
    }

    suspend fun removeExplicitRule(targetType: String, targetValue: String) {
        withContext(Dispatchers.IO) {
            explicitRuleDao.deleteRule(targetType, targetValue)
            cachedSourceRecommendations = null
        }
    }

    suspend fun unmuteKeyword(keyword: String) {
        val clean = keyword.trim()
        if (clean.isEmpty()) return
        withContext(Dispatchers.IO) {
            explicitRuleDao.deleteRule("KEYWORD", clean)
            val currentBlacklist = settingsRepository.keywordBlacklist.first()
            val updated = currentBlacklist.filterNot { it.equals(clean, ignoreCase = true) }.toSet()
            if (updated.size != currentBlacklist.size) {
                settingsRepository.setKeywordBlacklist(updated)
            }
            cachedSourceRecommendations = null
        }
    }

    suspend fun getInterestProfileSnapshot(): InterestProfileSnapshot = withContext(Dispatchers.Default) {
        val sixtyDaysAgo = System.currentTimeMillis() - 60L * 24L * 3_600_000L
        val events = withContext(Dispatchers.IO) { interactionEventDao.getRecentEventsOnce(sixtyDaysAgo) }
        val articles = withContext(Dispatchers.IO) { articleDao.getAllArticlesOnce() }
        val feeds = withContext(Dispatchers.IO) { feedDao.getAllFeeds().first() }
        val whitelist = settingsRepository.keywordWhitelist.first()
        val blacklist = settingsRepository.keywordBlacklist.first()
        val rules = withContext(Dispatchers.IO) { explicitRuleDao.getAllRulesOnce() }

        InterestProfileAnalytics.build(
            events = events,
            articlesById = articles.associateBy { it.id },
            feedsById = feeds.associateBy { it.id },
            whitelist = whitelist,
            blacklist = blacklist,
            explicitRules = rules
        )
    }

    private fun recentEventsFlow(): Flow<List<InteractionEventEntity>> {
        val sixtyDaysAgo = System.currentTimeMillis() - 60L * 24L * 3_600_000L
        return interactionEventDao.getRecentEvents(sixtyDaysAgo)
    }

    @OptIn(FlowPreview::class)
    val userProfile: StateFlow<UserProfile> = run {
        val baseInputs = combine(
            recentEventsFlow(),
            articleDao.getRecentArticlesFlow(300),
            feedDao.getAllFeeds(),
            searchHistoryDao.getRecentSearches()
        ) { events, articles, feeds, searches ->
            Quad(events, articles, feeds, searches)
        }
        val ruleInputs = combine(
            settingsRepository.keywordWhitelist,
            settingsRepository.keywordBlacklist,
            explicitRuleDao.getAllRules()
        ) { whitelist, blacklist, rules ->
            Triple(whitelist, blacklist, rules)
        }
        combine(baseInputs, ruleInputs) { (events, articles, feeds, searches), (whitelist, blacklist, rules) ->
            Pair(Quad(events, articles, feeds, searches), Triple(whitelist, blacklist, rules))
        }
            .debounce(200L)
            .map { (base, rules) ->
                UserProfileEngine.buildProfile(
                    events = base.first,
                    articlesById = base.second.associateBy { it.id },
                    feedsById = base.third.associateBy { it.id },
                    searches = base.fourth,
                    whitelist = rules.first,
                    blacklist = rules.second,
                    explicitRules = rules.third
                )
            }
            .flowOn(Dispatchers.Default)
            .stateIn(repoScope, SharingStarted.WhileSubscribed(60_000L), UserProfile.EMPTY)
    }

    @OptIn(FlowPreview::class)
    val topStoriesClusters: StateFlow<List<StoryCluster>> = combine(
        articleDao.getRecentArticlesFlow(250),
        feedDao.getAllFeeds(),
        settingsRepository.keywordBlacklist,
        settingsRepository.hiddenCategories,
        userProfile,
        unreadOnly
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val articles = values[0] as List<ArticleEntity>
        @Suppress("UNCHECKED_CAST")
        val feeds = values[1] as List<FeedEntity>
        @Suppress("UNCHECKED_CAST")
        val blacklist = values[2] as Set<String>
        @Suppress("UNCHECKED_CAST")
        val hiddenCats = values[3] as Set<String>
        val profile = values[4] as UserProfile
        val onlyUnread = values[5] as Boolean
        Triple(Quad(articles, feeds, blacklist, profile), onlyUnread, hiddenCats)
    }
        .debounce(150L)
        .map { (quad, onlyUnread, hiddenCats) ->
            val (articles, feeds, blacklist, profile) = quad
            val hiddenLower = hiddenCats.map { it.trim().lowercase() }.toSet()
            val unreadFiltered = if (onlyUnread) articles.filter { !it.isRead } else articles
            val catFiltered = if (hiddenLower.isEmpty()) unreadFiltered else unreadFiltered.filter {
                it.category.trim().lowercase() !in hiddenLower
            }
            val filtered = filterArticles(catFiltered, blacklist)
            val feedsById = feeds.associateBy { it.id }
            StoryClusterEngine.clusterArticles(
                articles = filtered,
                feedsById = feedsById,
                feedAffinities = profile.feedAffinities
            )
        }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .stateIn(repoScope, SharingStarted.WhileSubscribed(60_000L), emptyList())

    @OptIn(FlowPreview::class)
    val forYouClusters: StateFlow<List<StoryCluster>> = run {
        val contentFlow = combine(
            articleDao.getRecentArticlesFlow(250),
            feedDao.getAllFeeds(),
            userProfile,
            unreadOnly
        ) { articles, feeds, profile, onlyUnread ->
            Quad(articles, feeds, profile, onlyUnread)
        }
        val prefFlow = combine(
            settingsRepository.keywordWhitelist,
            settingsRepository.keywordBlacklist,
            explicitRuleDao.getAllRules(),
            feedFocusMode
        ) { whitelist, blacklist, rules, focusMode ->
            Quad(whitelist, blacklist, rules, focusMode)
        }
        combine(contentFlow, prefFlow, settingsRepository.hiddenCategories) { content, prefs, hiddenCats ->
            Triple(content, prefs, hiddenCats)
        }
            .debounce(150L)
            .map { (content, prefs, hiddenCats) ->
                val (articles, feeds, profile, onlyUnread) = content
                val (whitelist, blacklist, rules, focusMode) = prefs
                val hiddenLower = hiddenCats.map { it.trim().lowercase() }.toSet()
                val unreadArticles = if (onlyUnread) articles.filter { !it.isRead } else articles
                val visibleArticles = if (hiddenLower.isEmpty()) unreadArticles else unreadArticles.filter {
                    it.category.trim().lowercase() !in hiddenLower
                }
                val feedsById = feeds.associateBy { it.id }
                val clusters = StoryClusterEngine.clusterArticles(
                    articles = visibleArticles,
                    feedsById = feedsById,
                    feedAffinities = profile.feedAffinities
                )
                UserProfileEngine.rankForYou(
                    clusters = clusters,
                    profile = profile,
                    feedsById = feedsById,
                    whitelist = whitelist,
                    blacklist = blacklist,
                    explicitRules = rules,
                    focusMode = focusMode
                )
            }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)
            .stateIn(repoScope, SharingStarted.WhileSubscribed(60_000L), emptyList())
    }

    fun getTopStoriesClusters(): Flow<List<StoryCluster>> = topStoriesClusters

    fun getForYouClusters(): Flow<List<StoryCluster>> = forYouClusters

    suspend fun getRecommendedSources(
        forceRefresh: Boolean = false,
        validateWithRss: Boolean = true
    ): List<SourceRecommendation> {
        if (!forceRefresh) {
            cachedSourceRecommendations?.let { return it }
        }
        return withContext(Dispatchers.Default) {
            val now = System.currentTimeMillis()
            val sixtyDaysAgo = now - 60L * 24L * 3_600_000L
            val threeDaysAgo = now - 72L * 3_600_000L

            val feeds = withContext(Dispatchers.IO) { feedDao.getAllFeeds().first() }
            val allArticles = withContext(Dispatchers.IO) { articleDao.getAllArticlesOnce() }
            val recentArticles = withContext(Dispatchers.IO) { articleDao.getRecentArticlesSince(threeDaysAgo) }
            val events = withContext(Dispatchers.IO) { interactionEventDao.getRecentEventsOnce(sixtyDaysAgo) }
            val searches = withContext(Dispatchers.IO) { searchHistoryDao.getRecentSearches().first() }
            val whitelist = settingsRepository.keywordWhitelist.first()
            val blacklist = settingsRepository.keywordBlacklist.first()
            val rules = withContext(Dispatchers.IO) { explicitRuleDao.getAllRulesOnce() }
            val broken = settingsRepository.brokenFeeds.first()

            val profile = UserProfileEngine.buildProfile(
                events = events,
                articlesById = allArticles.associateBy { it.id },
                feedsById = feeds.associateBy { it.id },
                searches = searches,
                whitelist = whitelist,
                blacklist = blacklist,
                explicitRules = rules,
                nowMillis = now
            )

            val candidates = SourceRecommenderEngine.selectCandidates(
                allSuggested = suggestedFeeds,
                subscribedFeeds = feeds,
                brokenUrls = broken,
                profile = profile,
                maxCandidates = 16
            )

            val finalRecommendations = if (validateWithRss && candidates.isNotEmpty()) {
                val topToValidate = candidates.take(8)
                val fetchedByUrl = withContext(Dispatchers.IO) {
                    topToValidate.map { candidate ->
                        async {
                            val parsed = withTimeoutOrNull(4500L) {
                                try {
                                    rssParser.parse(candidate.feed.url).take(10)
                                } catch (_: Exception) {
                                    emptyList<Article>()
                                }
                            } ?: emptyList()
                            candidate.feed.url to parsed
                        }
                    }.awaitAll().toMap()
                }
                SourceRecommenderEngine.rerankWithFetchedHeadlines(
                    candidates = candidates,
                    fetchedHeadlinesByUrl = fetchedByUrl,
                    existingRecentArticles = recentArticles,
                    profile = profile,
                    maxResults = 10
                )
            } else {
                candidates.take(10)
            }

            cachedSourceRecommendations = finalRecommendations
            finalRecommendations
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    suspend fun saveSearch(query: String) {
        searchHistoryDao.insertSearch(SearchHistoryEntity(query = query))
    }

    suspend fun clearHistory() {
        searchHistoryDao.clearHistory()
    }
    
    suspend fun deleteHistoryItem(item: SearchHistoryEntity) {
        searchHistoryDao.deleteSearch(item)
    }

    fun getAllArticles(): Flow<List<ArticleEntity>> {
        return combine(
            articleDao.getAllArticles(),
            settingsRepository.keywordBlacklist
        ) { articles, blacklist ->
            filterArticles(articles, blacklist)
        }
    }
    
    fun getForYouArticles(): Flow<List<ArticleEntity>> {
         return combine(
            articleDao.getAllArticles(),
            settingsRepository.keywordWhitelist,
            settingsRepository.keywordBlacklist
        ) { articles, whitelist, blacklist ->
            val blacklisted = filterArticles(articles, blacklist)
            if (whitelist.isEmpty()) {
                emptyList() // Return empty if no interests defined, UI handles "Add Interests" prompt
            } else {
                val whitelistPatterns = KeywordMatcher.compilePatterns(whitelist)
                blacklisted.filter { article ->
                    whitelistPatterns.any { pattern -> pattern.containsMatchIn(article.title) }
                }
            }
        }
    }

    fun getArticlesByCategory(category: String): Flow<List<ArticleEntity>> {
        val flow = if (category == "All") {
            articleDao.getAllArticles()
        } else {
            articleDao.getArticlesByCategory(category)
        }
        
        return combine(flow, settingsRepository.keywordBlacklist, unreadOnly) { articles, blacklist, onlyUnread ->
            val unreadFiltered = if (onlyUnread) articles.filter { !it.isRead } else articles
            filterArticles(unreadFiltered, blacklist)
        }
    }
    
    private fun filterArticles(articles: List<ArticleEntity>, blacklist: Set<String>): List<ArticleEntity> {
        val noWeather = articles.filterNot { StoryClusterEngine.isNonNewsTemplate(it.title) }
        if (blacklist.isEmpty()) return noWeather
        val patterns = KeywordMatcher.compilePatterns(blacklist)
        return noWeather.filter { article ->
            patterns.none { pattern -> pattern.containsMatchIn(article.title) }
        }
    }

    suspend fun getFeedCount(): Int = feedDao.getFeedCount()

    // Returns null on success, or an error message describing the failure
    suspend fun addFeed(url: String, title: String, categories: List<String>, country: String = "Global"): String? {
        // Validate feed: ensure it's reachable and a valid RSS/Atom feed and has at least one item
        return try {
            val parsed = withContext(Dispatchers.IO) {
                rssParser.parse(url)
            }
            if (parsed.isEmpty()) {
                // Consider empty feeds invalid for adding
                "Feed parsed but contains no items"
            } else {
                // If parse succeeds and has items, insert
                feedDao.insertFeed(FeedEntity(url = url, title = title, categories = categories, country = country))
                cachedSourceRecommendations = null
                syncFeeds()
                null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            // Mark as broken for future filtering
            try {
                markFeedAsBroken(url)
            } catch (_: Exception) {}
            // Return a concise error message
            e.message ?: "Unknown error"
        }
    }

    suspend fun insertFeedDirect(
        url: String,
        title: String,
        categories: List<String>,
        country: String = "Global"
    ) = withContext(Dispatchers.IO) {
        feedDao.insertFeed(FeedEntity(url = url, title = title, categories = categories, country = country))
        cachedSourceRecommendations = null
    }

    suspend fun discoverFeeds(pageUrl: String): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        rssParser.discoverFeedUrls(pageUrl)
    }

    suspend fun exportOpml(): String = withContext(Dispatchers.IO) {
        val feeds = feedDao.getAllFeeds().first()
        val grouped = feeds.groupBy { feed ->
            feed.categories.firstOrNull()?.takeIf { it.isNotBlank() } ?: "General"
        }
        buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            append("<opml version=\"2.0\">\n")
            append("  <head>\n")
            append("    <title>Strogoff Feeds</title>\n")
            append("  </head>\n")
            append("  <body>\n")
            for ((category, categoryFeeds) in grouped) {
                val escapedCategory = escapeXml(category)
                append("    <outline text=\"$escapedCategory\" title=\"$escapedCategory\">\n")
                for (feed in categoryFeeds) {
                    val escapedTitle = escapeXml(feed.title)
                    val escapedUrl = escapeXml(feed.url)
                    append("      <outline type=\"rss\" text=\"$escapedTitle\" title=\"$escapedTitle\" xmlUrl=\"$escapedUrl\"/>\n")
                }
                append("    </outline>\n")
            }
            append("  </body>\n")
            append("</opml>\n")
        }
    }

    suspend fun importOpml(opmlContent: String): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val parser = android.util.Xml.newPullParser()
            parser.setFeature(org.xmlpull.v1.XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(java.io.StringReader(opmlContent))

            val existingUrls = feedDao.getAllFeeds().first().map { it.url }.toMutableSet()
            val categoryStack = ArrayDeque<String?>()
            var addedCount = 0

            var eventType = parser.eventType
            while (eventType != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    org.xmlpull.v1.XmlPullParser.START_TAG -> {
                        if (parser.name.equals("outline", ignoreCase = true)) {
                            var xmlUrl: String? = null
                            var titleAttr: String? = null
                            var textAttr: String? = null

                            for (i in 0 until parser.attributeCount) {
                                val attrName = parser.getAttributeName(i)
                                val attrValue = parser.getAttributeValue(i)
                                when {
                                    attrName.equals("xmlUrl", ignoreCase = true) -> xmlUrl = attrValue
                                    attrName.equals("title", ignoreCase = true) -> titleAttr = attrValue
                                    attrName.equals("text", ignoreCase = true) -> textAttr = attrValue
                                }
                            }

                            val cleanUrl = xmlUrl?.trim()
                            val label = (titleAttr ?: textAttr)?.trim()?.takeIf { it.isNotEmpty() }

                            if (!cleanUrl.isNullOrEmpty()) {
                                val parentCategory = categoryStack.lastOrNull { !it.isNullOrBlank() } ?: "General"
                                categoryStack.addLast(null)
                                if (existingUrls.add(cleanUrl)) {
                                    feedDao.insertFeed(
                                        FeedEntity(
                                            url = cleanUrl,
                                            title = label ?: cleanUrl,
                                            categories = listOf(parentCategory),
                                            country = "Global"
                                        )
                                    )
                                    addedCount++
                                }
                            } else {
                                categoryStack.addLast(label)
                            }
                        }
                    }
                    org.xmlpull.v1.XmlPullParser.END_TAG -> {
                        if (parser.name.equals("outline", ignoreCase = true) && categoryStack.isNotEmpty()) {
                            categoryStack.removeLast()
                        }
                    }
                }
                eventType = parser.next()
            }

            if (addedCount > 0) {
                cachedSourceRecommendations = null
                repoScope.launch { syncFeeds() }
            }
            Result.success(addedCount)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun escapeXml(input: String): String {
        return input
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    suspend fun markFeedAsBroken(url: String) {
        settingsRepository.addBrokenFeed(url)
    }

    suspend fun validateAllFeeds(): Map<String, String> {
        // Returns a map of broken feed URL -> Error message
        val feeds = feedDao.getAllFeeds().first()
        val broken = mutableMapOf<String, String>()
        
        withContext(Dispatchers.IO) {
            feeds.map { feed ->
                async {
                    try {
                        val result = rssParser.parse(feed.url)
                        if (result.isEmpty()) {
                            broken[feed.url] = "Feed is empty"
                            markFeedAsBroken(feed.url)
                        }
                    } catch (e: Exception) {
                        broken[feed.url] = e.message ?: "Unknown error"
                        markFeedAsBroken(feed.url)
                    }
                }
            }.awaitAll()
        }
        return broken
    }

    suspend fun deleteFeed(feed: FeedEntity) {
        feedDao.deleteFeed(feed)
        cachedSourceRecommendations = null
    }

    suspend fun checkSync() {
        val lastSync = settingsRepository.lastSync.first()
        val intervalStr = settingsRepository.refreshInterval.first()
        val intervalMillis = when(intervalStr) {
             "15_min" -> 15 * 60 * 1000L
             "30_min" -> 30 * 60 * 1000L
             "1_hour" -> 60 * 60 * 1000L
             "daily" -> 24 * 60 * 60 * 1000L
             else -> 30 * 60 * 1000L
        }
        
        if (System.currentTimeMillis() - lastSync > intervalMillis) {
             syncFeeds()
             settingsRepository.setLastSync(System.currentTimeMillis())
        }
    }

    suspend fun syncFeeds(categoryFilter: String? = null) {
        withContext(Dispatchers.IO) {
            // Clean up any legacy blank-title unsaved articles
            articleDao.deleteBlankTitleArticles()
            val isWifi = NetworkUtils.isUnmeteredWifi(context)
            val allFeeds = feedDao.getAllFeeds().first()
            val feeds = if (!isWifi && !categoryFilter.isNullOrBlank() &&
                categoryFilter != "Top Stories" && categoryFilter != "For You" && categoryFilter != "Saved"
            ) {
                // On mobile data inside a specific category, prioritize syncing only that category's feeds
                allFeeds.filter { feed ->
                    feed.categories.any { it.equals(categoryFilter, ignoreCase = true) }
                }.ifEmpty { allFeeds }
            } else {
                allFeeds
            }
            val existingArticles = articleDao.getRecentArticlesSince(
                System.currentTimeMillis() - 30L * 24L * 3_600_000L
            ).map { it.link }.toSet()
            val newlyInserted = mutableListOf<ArticleEntity>()

            val batchSize = if (isWifi) 8 else 3
            feeds.chunked(batchSize).forEach { batch ->
                val jobs = batch.map { feed ->
                    async {
                        try {
                            val parsedArticles = rssParser.parse(feed.url)
                            val newEntities = parsedArticles.filter { !existingArticles.contains(it.link) }.map { article ->
                                ArticleEntity(
                                    feedId = feed.id,
                                    title = article.title,
                                    link = article.link,
                                    description = article.description,
                                    imageUrl = article.imageUrl,
                                    pubDate = article.pubDate,
                                    pubDateMillis = DateUtils.parseDate(article.pubDate),
                                    category = feed.categories.firstOrNull() ?: "General"
                                )
                            }

                            if (newEntities.isNotEmpty()) {
                                articleDao.insertArticles(newEntities)
                                synchronized(newlyInserted) {
                                    newlyInserted.addAll(newEntities)
                                }
                            }
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }
                }
                jobs.awaitAll()
            }

            // On Wi-Fi: pre-cache thumbnails of top recent articles into Coil's disk cache
            if (isWifi && newlyInserted.isNotEmpty()) {
                val imageLoader = Coil.imageLoader(context)
                newlyInserted
                    .sortedByDescending { it.pubDateMillis }
                    .mapNotNull { it.imageUrl?.takeIf { url -> url.isNotBlank() } }
                    .distinct()
                    .take(20)
                    .forEach { imageUrl ->
                        val req = ImageRequest.Builder(context)
                            .data(imageUrl)
                            .size(320, 320)
                            .diskCachePolicy(CachePolicy.ENABLED)
                            .memoryCachePolicy(CachePolicy.DISABLED)
                            .build()
                        imageLoader.enqueue(req)
                    }
            }

            if (newlyInserted.isNotEmpty()) {
                NewsNotificationCoordinator.evaluateAndNotify(
                    context = context,
                    settingsRepository = settingsRepository,
                    articleDao = articleDao,
                    feedDao = feedDao
                )
            }
        }
    }
    
    private val notificationHelper = NotificationHelper(context)

    suspend fun hideArticle(articleId: Long) {
        withContext(Dispatchers.IO) {
            val article = articleDao.getAllArticlesOnce().firstOrNull { it.id == articleId }
            articleDao.hideArticle(articleId)
            interactionEventDao.insertEvent(
                InteractionEventEntity(
                    articleId = articleId,
                    feedId = article?.feedId,
                    articleLink = article?.link,
                    eventType = "HIDE",
                    payload = article?.title
                )
            )
            cachedSourceRecommendations = null
        }
    }

    suspend fun search(query: String): List<ArticleEntity> {
        return articleDao.searchArticles(query) // DAO usually needs wildcards if not added there
    }

    // Allow updating tab order from UI
    suspend fun setTabOrder(order: List<String>) {
        settingsRepository.setTabOrder(order)
    }
    
    val suggestedFeeds: List<SuggestedFeed> by lazy {
        try {
            val inputStream = context.assets.open("suggested_feeds.json")
            val jsonString = inputStream.bufferedReader().use { it.readText() }
            val jsonArray = org.json.JSONArray(jsonString)
            val result = mutableListOf<SuggestedFeed>()
            
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val cats = mutableListOf<String>()
                val catArray = obj.optJSONArray("categories")
                if (catArray != null) {
                    for (j in 0 until catArray.length()) {
                        cats.add(normalizeCategory(catArray.getString(j)))
                    }
                } else {
                    cats.add("General")
                }
                
                val urlVal = obj.optString("url", "")
                val titleVal = obj.optString("title", "")
                
                if (urlVal.isNotBlank() && titleVal.isNotBlank()) {
                    result.add(
                        SuggestedFeed(
                            url = urlVal,
                            title = titleVal,
                            categories = cats,
                            country = obj.optString("country", "Global")
                        )
                    )
                }
            }
            result
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    suspend fun searchFeedspot(query: String, token: String): List<SuggestedFeed> {
        if (token.isBlank() || query.isBlank()) return emptyList()
        return withContext(Dispatchers.IO) {
            try {
                val encodedQuery = java.net.URLEncoder.encode(query, "UTF-8").replace("+", "%20")
                val url = "https://api.feedspot.com/v1/search.json?query=$encodedQuery&filter=all"
                val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                connection.setRequestProperty("Authorization", token.trim())
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Mobile; rv:109.0) Gecko/109.0 Firefox/112.0")
                connection.setRequestProperty("Accept", "application/json")
                connection.requestMethod = "GET"
                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                
                if (connection.responseCode == 200) {
                    val stream = connection.inputStream
                    val response = stream.bufferedReader().use { it.readText() }
                    
                    if (response.trim().startsWith("[")) {
                        val jsonArray = org.json.JSONArray(response)
                        val result = mutableListOf<SuggestedFeed>()
                        for (i in 0 until jsonArray.length()) {
                            val obj = jsonArray.getJSONObject(i)
                            val feedName = obj.optString("feed_name")
                            val feedUrl = obj.optString("feed_url")
                            val domain = obj.optString("feed_domain", "Global")
                            
                            if (feedUrl.isNotEmpty() && feedName.isNotEmpty()) {
                                result.add(
                                    SuggestedFeed(
                                        url = feedUrl,
                                        title = feedName,
                                        categories = listOf("Feedspot"),
                                        country = domain
                                    )
                                )
                            }
                        }
                        result
                    } else {
                        // Possibly an error object
                        emptyList()
                    }
                } else {
                    emptyList()
                }
            } catch (e: Exception) {
                e.printStackTrace()
                emptyList()
            }
        }
    }

    suspend fun updateFeed(feed: FeedEntity) {
        withContext(Dispatchers.IO) {
            feedDao.updateFeed(feed)
            articleDao.deleteArticlesByFeed(feed.id) // Clear cached articles to force refetch under the new category
        }
    }

    private fun normalizeCategory(value: String): String {
        val normalized = value.trim().uppercase()
        return when {
            normalized.contains("TECH") -> "Technology"
            normalized.contains("POLIT") -> "Politics"
            normalized.contains("SPORT") -> "Sports"
            normalized.contains("FINAN") || normalized.contains("ECON") -> "Finance"
            normalized.contains("WORLD") -> "World"
            normalized.contains("CIENCIA") || normalized.contains("SCIENCE") -> "Science"
            normalized.contains("SALUD") || normalized.contains("HEALTH") -> "Health"
            normalized == "GENERAL" -> "General"
            else -> {
                val word = value.trim()
                if (word.isNotEmpty()) {
                    word.first().uppercase() + word.substring(1).lowercase()
                } else {
                    "General"
                }
            }
        }
    }
}
