package com.museovirtualnacional.strogoff.domain.recommendation

import com.museovirtualnacional.strogoff.data.local.entity.ArticleEntity
import com.museovirtualnacional.strogoff.data.local.entity.EditorialLine
import com.museovirtualnacional.strogoff.data.local.entity.ExplicitRuleEntity
import com.museovirtualnacional.strogoff.data.local.entity.FeedEntity
import com.museovirtualnacional.strogoff.data.local.entity.InteractionEventEntity
import com.museovirtualnacional.strogoff.data.local.entity.SearchHistoryEntity
import java.util.Locale
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tanh

object UserProfileEngine {

    private const val MILLIS_PER_HOUR = 3_600_000.0
    private const val MILLIS_PER_DAY = 86_400_000.0
    private const val HALF_LIFE_DAYS = 14.0

    fun buildProfile(
        events: List<InteractionEventEntity>,
        articlesById: Map<Long, ArticleEntity>,
        feedsById: Map<Int, FeedEntity>,
        searches: List<SearchHistoryEntity>,
        whitelist: Set<String>,
        blacklist: Set<String>,
        explicitRules: List<ExplicitRuleEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): UserProfile {
        val rawTerms = HashMap<String, Double>()
        val rawFeeds = HashMap<Int, Double>()
        val rawCategories = HashMap<String, Double>()
        val countryTotals = HashMap<String, Double>()
        val editorialTotals = HashMap<EditorialLine, Double>()

        for (event in events) {
            val baseWeight = eventWeight(event)
            if (baseWeight == 0.0) continue
            val decay = computeDecay(event.timestamp, nowMillis)
            val weighted = baseWeight * decay

            when (event.eventType.uppercase(Locale.ROOT)) {
                "BOOST_TOPIC", "MUTE_TOPIC" -> {
                    val payload = event.payload.orEmpty()
                    for (token in TextTokenizer.normalizeAndTokenize(payload).distinct()) {
                        rawTerms[token] = (rawTerms[token] ?: 0.0) + weighted
                    }
                }
                "BOOST_SOURCE", "MUTE_SOURCE" -> {
                    val feedId = event.feedId ?: event.articleId?.let { articlesById[it]?.feedId }
                    if (feedId != null) {
                        rawFeeds[feedId] = (rawFeeds[feedId] ?: 0.0) + weighted
                    }
                }
                "LIKE", "DISLIKE" -> {
                    // Reinforce or penalize the topic/terms and category WITHOUT boosting/muting
                    // the source feedId, so liking a story read elsewhere doesn't saturate one outlet.
                    val article = event.articleId?.let { articlesById[it] }
                    if (article != null) {
                        val titleTokens = TextTokenizer.normalizeAndTokenize(article.title).distinct()
                        val descTokens = TextTokenizer.normalizeAndTokenize(
                            (article.description ?: "").take(200)
                        ).distinct()
                        for (token in titleTokens) {
                            rawTerms[token] = (rawTerms[token] ?: 0.0) + weighted
                        }
                        val titleSet = titleTokens.toSet()
                        for (token in descTokens) {
                            if (token !in titleSet) {
                                rawTerms[token] = (rawTerms[token] ?: 0.0) + weighted * 0.5
                            }
                        }
                        if (article.category.isNotBlank()) {
                            rawCategories[article.category] =
                                (rawCategories[article.category] ?: 0.0) + weighted
                        }
                    } else if (!event.payload.isNullOrBlank()) {
                        for (token in TextTokenizer.normalizeAndTokenize(event.payload).distinct()) {
                            rawTerms[token] = (rawTerms[token] ?: 0.0) + weighted
                        }
                    }
                }
                else -> {
                    val article = event.articleId?.let { articlesById[it] }
                    val feedId = event.feedId ?: article?.feedId

                    if (feedId != null) {
                        rawFeeds[feedId] = (rawFeeds[feedId] ?: 0.0) + weighted
                        if (weighted > 0.0) {
                            val feed = feedsById[feedId]
                            if (feed != null) {
                                if (feed.country.isNotBlank()) {
                                    countryTotals[feed.country] =
                                        (countryTotals[feed.country] ?: 0.0) + weighted
                                }
                                editorialTotals[feed.editorialLine] =
                                    (editorialTotals[feed.editorialLine] ?: 0.0) + weighted
                                for (cat in feed.categories) {
                                    if (cat.isNotBlank()) {
                                        rawCategories[cat] =
                                            (rawCategories[cat] ?: 0.0) + weighted * 0.5
                                    }
                                }
                            }
                        }
                    }

                    if (article != null) {
                        val titleTokens = TextTokenizer.normalizeAndTokenize(article.title).distinct()
                        val descTokens = TextTokenizer.normalizeAndTokenize(
                            (article.description ?: "").take(200)
                        ).distinct()

                        for (token in titleTokens) {
                            rawTerms[token] = (rawTerms[token] ?: 0.0) + weighted
                        }
                        val titleSet = titleTokens.toSet()
                        for (token in descTokens) {
                            if (token !in titleSet) {
                                rawTerms[token] = (rawTerms[token] ?: 0.0) + weighted * 0.5
                            }
                        }
                        if (article.category.isNotBlank()) {
                            rawCategories[article.category] =
                                (rawCategories[article.category] ?: 0.0) + weighted
                        }
                    } else if (!event.payload.isNullOrBlank()) {
                        for (token in TextTokenizer.normalizeAndTokenize(event.payload).distinct()) {
                            rawTerms[token] = (rawTerms[token] ?: 0.0) + weighted
                        }
                    }
                }
            }
        }

        // Incorporate search history (+1.5 * decay)
        for (search in searches) {
            val decay = computeDecay(search.timestamp, nowMillis)
            val weighted = 1.5 * decay
            for (token in TextTokenizer.normalizeAndTokenize(search.query).distinct()) {
                rawTerms[token] = (rawTerms[token] ?: 0.0) + weighted
            }
        }

        // Incorporate whitelist (+3.5) and blacklist (-4.0)
        for (entry in whitelist) {
            for (token in TextTokenizer.normalizeAndTokenize(entry).distinct()) {
                rawTerms[token] = (rawTerms[token] ?: 0.0) + 3.5
            }
        }
        for (entry in blacklist) {
            for (token in TextTokenizer.normalizeAndTokenize(entry).distinct()) {
                rawTerms[token] = (rawTerms[token] ?: 0.0) - 4.0
            }
        }

        // Incorporate explicit rules
        for (rule in explicitRules) {
            val sign = when {
                rule.sentiment > 0 -> 1.0
                rule.sentiment < 0 -> -1.0
                else -> 0.0
            }
            if (sign == 0.0) continue
            val targetValue = rule.targetValue.trim()
            if (targetValue.isEmpty()) continue

            when (rule.targetType.uppercase(Locale.ROOT)) {
                "SOURCE" -> {
                    val feedId = targetValue.toIntOrNull()
                        ?: feedsById.values.firstOrNull {
                            it.url.equals(targetValue, ignoreCase = true) ||
                                it.title.equals(targetValue, ignoreCase = true)
                        }?.id
                    if (feedId != null) {
                        rawFeeds[feedId] = (rawFeeds[feedId] ?: 0.0) + sign * 3.0
                    }
                }
                "KEYWORD" -> {
                    for (token in TextTokenizer.normalizeAndTokenize(targetValue).distinct()) {
                        rawTerms[token] = (rawTerms[token] ?: 0.0) + sign * 3.5
                    }
                }
                "CATEGORY" -> {
                    rawCategories[targetValue] = (rawCategories[targetValue] ?: 0.0) + sign * 2.5
                }
            }
        }

        val normalizedTerms = normalizeSignedVector(rawTerms)
        val normalizedFeeds = rawFeeds.mapValues { (_, v) -> tanh(v / 3.0) }
        val normalizedCategories = rawCategories.mapValues { (_, v) -> tanh(v / 3.0) }

        val countrySum = countryTotals.values.sum()
        val countryDistribution = if (countrySum > 0.0) {
            countryTotals.mapValues { (_, v) -> v / countrySum }
        } else {
            emptyMap()
        }

        val editorialSum = editorialTotals.values.sum()
        val editorialDistribution = if (editorialSum > 0.0) {
            editorialTotals.mapValues { (_, v) -> v / editorialSum }
        } else {
            emptyMap()
        }

        val topTopics = normalizedTerms.entries
            .filter { it.value > 0.0 }
            .sortedByDescending { it.value }
            .take(10)
            .map { it.key }

        return UserProfile(
            termWeights = normalizedTerms,
            feedAffinities = normalizedFeeds,
            categoryAffinities = normalizedCategories,
            countryDistribution = countryDistribution,
            editorialDistribution = editorialDistribution,
            topTopics = topTopics,
            totalInteractions = events.size
        )
    }

    fun rankForYou(
        clusters: List<StoryCluster>,
        profile: UserProfile,
        feedsById: Map<Int, FeedEntity>,
        whitelist: Set<String>,
        blacklist: Set<String>,
        explicitRules: List<ExplicitRuleEntity>,
        focusMode: FeedFocusMode,
        nowMillis: Long = System.currentTimeMillis()
    ): List<StoryCluster> {
        if (clusters.isEmpty()) return emptyList()

        val positiveProfile = profile.termWeights.filterValues { it > 0.0 }
        val negativeProfile = profile.termWeights
            .filterValues { it < 0.0 }
            .mapValues { (_, v) -> -v }

        val isColdStart = profile.totalInteractions < 3

        data class EvaluatedCluster(
            val cluster: StoryCluster,
            val ruleState: RuleState,
            val profileSim: Double,
            val feedAffinity: Double,
            val score: Double,
            val reasons: List<String>
        )

        val evaluated = clusters.map { cluster ->
            val (ruleState, likedReason) = evaluateRules(
                cluster = cluster,
                feedsById = feedsById,
                whitelist = whitelist,
                blacklist = blacklist,
                explicitRules = explicitRules
            )

            val primary = cluster.primaryArticle
            val articleText = "${primary.title} ${primary.title} ${(primary.description ?: "").take(240)}"
            val articleTokens = TextTokenizer.normalizeAndTokenize(articleText)
            val articleVector = TextTokenizer.computeTermVector(articleTokens)

            val posSim = TextTokenizer.cosineSimilarity(articleVector, positiveProfile)
            val negSim = TextTokenizer.cosineSimilarity(articleVector, negativeProfile)
            val profileSim = posSim - 0.6 * negSim

            val feedAffinity = profile.feedAffinities[primary.feedId] ?: 0.0
            val catAffinity = profile.categoryAffinities[primary.category]
                ?: profile.categoryAffinities.entries.firstOrNull {
                    it.key.equals(primary.category, ignoreCase = true)
                }?.value
                ?: 0.0
            val normalizedAffinity = (feedAffinity * 0.65 + catAffinity * 0.35).coerceIn(-1.0, 1.0)

            val latestPubMillis = max(
                primary.pubDateMillis,
                cluster.relatedArticles.maxOfOrNull { it.pubDateMillis } ?: 0L
            )
            val ageHours = if (latestPubMillis > 0L) {
                max(0.0, (nowMillis - latestPubMillis) / MILLIS_PER_HOUR)
            } else {
                24.0
            }
            val recency = exp(-ageHours / 24.0)

            val explicitBoost = when (ruleState) {
                RuleState.LIKED -> 0.25
                RuleState.DISLIKED -> -0.40
                RuleState.NEUTRAL -> 0.0
            }

            var score = 0.40 * profileSim +
                explicitBoost +
                0.15 * normalizedAffinity +
                0.20 * recency

            if (isColdStart) {
                val normalizedTop = cluster.topStoryScore / (1.0 + max(0.0, cluster.topStoryScore))
                score += 0.30 * normalizedTop + 0.10 * max(0.0, catAffinity)
            }

            if (primary.isRead) {
                score = if (score > 0.0) score * 0.35 else score - 0.15
            }

            val topMatchedTopic = articleTokens
                .distinct()
                .mapNotNull { token -> positiveProfile[token]?.let { token to it } }
                .maxByOrNull { it.second }
                ?.first

            val reasons = buildReasons(
                likedReason = likedReason,
                topMatchedTopic = if (posSim >= 0.10) topMatchedTopic else null,
                feedAffinity = feedAffinity,
                distinctFeedCount = cluster.distinctFeedCount,
                isColdStart = isColdStart,
                topStoryScore = cluster.topStoryScore
            )

            EvaluatedCluster(
                cluster = cluster,
                ruleState = ruleState,
                profileSim = profileSim,
                feedAffinity = feedAffinity,
                score = score,
                reasons = reasons
            )
        }

        val filtered = when (focusMode) {
            FeedFocusMode.ALL -> evaluated
            FeedFocusMode.BALANCED -> evaluated.filter { it.ruleState != RuleState.DISLIKED }
            FeedFocusMode.FOCUS -> {
                val strictMatches = evaluated.filter { item ->
                    item.ruleState == RuleState.LIKED || (
                        item.ruleState != RuleState.DISLIKED && (
                            item.profileSim >= 0.15 ||
                                item.feedAffinity >= 0.5 ||
                                (isColdStart && item.cluster.distinctFeedCount >= 2)
                            )
                        )
                }
                if (strictMatches.isEmpty() && isColdStart) {
                    evaluated.filter { it.ruleState != RuleState.DISLIKED }
                } else {
                    strictMatches
                }
            }
        }

        if (filtered.isEmpty()) return emptyList()

        // Diversity / anti-saturation greedy re-ranking with periodic serendipity slot
        val remaining = filtered.toMutableList()
        val result = ArrayList<StoryCluster>(filtered.size)
        val recentFeedIds = ArrayDeque<Int>()
        val usedFeedIds = HashSet<Int>()
        val recentCategories = ArrayDeque<String>()
        val enableSerendipity = filtered.size >= 6

        while (remaining.isNotEmpty()) {
            val slotIndex = result.size
            val isSerendipitySlot = enableSerendipity && (slotIndex + 1) % 5 == 0

            var bestIdx = 0
            var bestAdjustedScore = Double.NEGATIVE_INFINITY

            for (i in remaining.indices) {
                val item = remaining[i]
                val feedId = item.cluster.primaryArticle.feedId
                val recentOccurrences = recentFeedIds.count { it == feedId }
                val saturationPenalty = recentOccurrences * 0.25

                val serendipityBoost = if (
                    isSerendipitySlot &&
                    item.ruleState != RuleState.DISLIKED &&
                    (feedId !in usedFeedIds || item.cluster.primaryArticle.category !in recentCategories)
                ) {
                    val normalizedTop = item.cluster.topStoryScore / (1.0 + max(0.0, item.cluster.topStoryScore))
                    0.20 * normalizedTop
                } else {
                    0.0
                }

                val adjusted = item.score - saturationPenalty + serendipityBoost
                if (adjusted > bestAdjustedScore) {
                    bestAdjustedScore = adjusted
                    bestIdx = i
                }
            }

            val chosen = remaining.removeAt(bestIdx)
            val chosenFeedId = chosen.cluster.primaryArticle.feedId
            usedFeedIds.add(chosenFeedId)
            recentFeedIds.addLast(chosenFeedId)
            if (recentFeedIds.size > 2) recentFeedIds.removeFirst()

            val chosenCategory = chosen.cluster.primaryArticle.category
            recentCategories.addLast(chosenCategory)
            if (recentCategories.size > 3) recentCategories.removeFirst()

            result.add(
                chosen.cluster.copy(
                    forYouScore = chosen.score,
                    reasons = chosen.reasons,
                    ruleState = chosen.ruleState
                )
            )
        }

        return result
    }

    private fun evaluateRules(
        cluster: StoryCluster,
        feedsById: Map<Int, FeedEntity>,
        whitelist: Set<String>,
        blacklist: Set<String>,
        explicitRules: List<ExplicitRuleEntity>
    ): Pair<RuleState, String?> {
        val allArticles = listOf(cluster.primaryArticle) + cluster.relatedArticles
        val normalizedTexts = allArticles.map { article ->
            TextTokenizer.normalizePlainText("${article.title} ${article.description.orEmpty()}")
        }
        val tokenSets = allArticles.map { article ->
            TextTokenizer.normalizeAndTokenize("${article.title} ${article.description.orEmpty()}").toSet()
        }

        var hasLiked = false
        var hasDisliked = false
        var likedReason: String? = null

        fun matchesKeyword(rawKeyword: String): Boolean {
            val normalizedKw = TextTokenizer.normalizePlainText(rawKeyword).trim()
            if (normalizedKw.isEmpty()) return false
            val kwTokens = TextTokenizer.normalizeAndTokenize(rawKeyword)
            return normalizedTexts.indices.any { idx ->
                val text = normalizedTexts[idx]
                if (kwTokens.size == 1 && normalizedKw.length >= 3) {
                    kwTokens[0] in tokenSets[idx] || containsWord(text, normalizedKw)
                } else {
                    containsWord(text, normalizedKw)
                }
            }
        }

        // Whitelist acts as LIKED keyword
        for (term in whitelist) {
            val trimmed = term.trim()
            if (trimmed.isNotEmpty() && matchesKeyword(trimmed)) {
                hasLiked = true
                if (likedReason == null) likedReason = "Matches '$trimmed'"
            }
        }

        // Blacklist acts as DISLIKED keyword
        for (term in blacklist) {
            val trimmed = term.trim()
            if (trimmed.isNotEmpty() && matchesKeyword(trimmed)) {
                hasDisliked = true
            }
        }

        // Explicit rules
        for (rule in explicitRules) {
            val target = rule.targetValue.trim()
            if (target.isEmpty() || rule.sentiment == 0) continue

            val matched = when (rule.targetType.uppercase(Locale.ROOT)) {
                "KEYWORD" -> matchesKeyword(target)
                "SOURCE" -> {
                    val targetId = target.toIntOrNull()
                    allArticles.any { article ->
                        val feed = feedsById[article.feedId]
                        (targetId != null && article.feedId == targetId) ||
                            feed?.url?.equals(target, ignoreCase = true) == true ||
                            feed?.title?.equals(target, ignoreCase = true) == true
                    }
                }
                "CATEGORY" -> {
                    allArticles.any { article ->
                        article.category.equals(target, ignoreCase = true) ||
                            feedsById[article.feedId]?.categories?.any {
                                it.equals(target, ignoreCase = true)
                            } == true
                    }
                }
                else -> false
            }

            if (matched) {
                if (rule.sentiment > 0) {
                    hasLiked = true
                    if (likedReason == null) {
                        likedReason = when (rule.targetType.uppercase(Locale.ROOT)) {
                            "KEYWORD" -> "Matches '$target'"
                            "CATEGORY" -> "Category: $target"
                            else -> "Preferred source"
                        }
                    }
                } else {
                    hasDisliked = true
                }
            }
        }

        // NewsBlur-style: Green Always Wins
        val state = when {
            hasLiked -> RuleState.LIKED
            hasDisliked -> RuleState.DISLIKED
            else -> RuleState.NEUTRAL
        }
        return state to likedReason
    }

    private fun containsWord(normalizedText: String, normalizedNeedle: String): Boolean {
        if (normalizedText.isEmpty() || normalizedNeedle.isEmpty()) return false
        var startIdx = normalizedText.indexOf(normalizedNeedle)
        while (startIdx >= 0) {
            val beforeOk = startIdx == 0 || !normalizedText[startIdx - 1].isLetterOrDigit()
            val endIdx = startIdx + normalizedNeedle.length
            val afterOk = endIdx == normalizedText.length || !normalizedText[endIdx].isLetterOrDigit()
            if (beforeOk && afterOk) return true
            startIdx = normalizedText.indexOf(normalizedNeedle, startIdx + 1)
        }
        return false
    }

    private fun buildReasons(
        likedReason: String?,
        topMatchedTopic: String?,
        feedAffinity: Double,
        distinctFeedCount: Int,
        isColdStart: Boolean,
        topStoryScore: Double
    ): List<String> {
        val reasons = ArrayList<String>(2)
        if (!likedReason.isNullOrBlank()) {
            reasons.add(likedReason)
        }
        if (reasons.size < 2 && !topMatchedTopic.isNullOrBlank()) {
            reasons.add("Topic: $topMatchedTopic")
        }
        if (reasons.size < 2 && feedAffinity >= 0.40) {
            reasons.add("Frequent source")
        }
        if (reasons.size < 2 && distinctFeedCount >= 2) {
            reasons.add("$distinctFeedCount sources")
        }
        if (reasons.size < 2 && isColdStart && topStoryScore >= 1.5) {
            reasons.add("Top story")
        }
        return reasons
    }

    private fun eventWeight(event: InteractionEventEntity): Double {
        return when (event.eventType.uppercase(Locale.ROOT)) {
            "SAVE" -> 3.0
            "SHARE" -> 2.5
            "LIKE" -> 2.0
            "READ" -> 1.5 + min(1.0, max(0L, event.dwellTimeMs) / 60_000.0)
            "OPEN" -> 0.4
            "BOUNCE" -> -0.5
            "HIDE" -> -2.0
            "DISLIKE" -> -2.5
            "UNSAVE" -> -1.0
            "BOOST_SOURCE" -> 2.0
            "MUTE_SOURCE" -> -3.0
            "BOOST_TOPIC" -> 2.5
            "MUTE_TOPIC" -> -3.0
            else -> 0.0
        }
    }

    private fun computeDecay(timestamp: Long, nowMillis: Long): Double {
        if (timestamp <= 0L) return 1.0
        val ageDays = max(0.0, (nowMillis - timestamp) / MILLIS_PER_DAY)
        return 0.5.pow(ageDays / HALF_LIFE_DAYS)
    }

    private fun normalizeSignedVector(raw: Map<String, Double>): Map<String, Double> {
        if (raw.isEmpty()) return emptyMap()
        var posSumSq = 0.0
        var negSumSq = 0.0
        for (value in raw.values) {
            if (value > 0.0) posSumSq += value * value
            else if (value < 0.0) negSumSq += value * value
        }
        val posNorm = sqrt(posSumSq)
        val negNorm = sqrt(negSumSq)

        val normalized = HashMap<String, Double>(raw.size)
        for ((term, value) in raw) {
            when {
                value > 0.0 && posNorm > 0.0 -> normalized[term] = value / posNorm
                value < 0.0 && negNorm > 0.0 -> normalized[term] = value / negNorm
            }
        }
        return normalized
    }
}
