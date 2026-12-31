package com.museovirtualnacional.strogoff.domain.recommendation

import com.museovirtualnacional.strogoff.data.local.entity.ArticleEntity
import com.museovirtualnacional.strogoff.data.local.entity.EditorialLine
import com.museovirtualnacional.strogoff.data.local.entity.FeedEntity
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

object StoryClusterEngine {

    private const val MILLIS_PER_HOUR = 3_600_000L
    private const val COSINE_THRESHOLD = 0.42
    private const val JACCARD_THRESHOLD = 0.45

    private data class IndexedArticle(
        val index: Long,
        val article: ArticleEntity,
        val vector: Map<String, Double>,
        val titleTokens: Set<String>
    )

    fun clusterArticles(
        articles: List<ArticleEntity>,
        feedsById: Map<Int, FeedEntity>,
        feedAffinities: Map<Int, Double> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis(),
        windowHours: Long = 48L
    ): List<StoryCluster> {
        val validArticles = articles.filter { it.title.isNotBlank() }
        if (validArticles.isEmpty()) return emptyList()

        val sorted = validArticles.sortedWith(
            compareByDescending<ArticleEntity> { it.pubDateMillis }
                .thenBy { it.id }
        )

        val docsByIndex = LinkedHashMap<Long, List<String>>(sorted.size)
        val titleTokensByIndex = HashMap<Long, Set<String>>(sorted.size)
        sorted.forEachIndexed { idx, article ->
            val key = idx.toLong()
            val descSnippet = (article.description ?: "").take(240)
            val combinedText = "${article.title} ${article.title} $descSnippet"
            docsByIndex[key] = TextTokenizer.normalizeAndTokenize(combinedText)
            titleTokensByIndex[key] = TextTokenizer.normalizeAndTokenize(article.title).toSet()
        }

        val vectors = TextTokenizer.computeTfIdfVectors(docsByIndex)
        val indexed = sorted.mapIndexed { idx, article ->
            val key = idx.toLong()
            IndexedArticle(
                index = key,
                article = article,
                vector = vectors[key].orEmpty(),
                titleTokens = titleTokensByIndex[key].orEmpty()
            )
        }

        val windowMillis = max(0L, windowHours) * MILLIS_PER_HOUR
        val buckets = ArrayList<MutableList<IndexedArticle>>()
        // Inverted index: token -> bucket indices that contain at least one article with that token
        val tokenToBuckets = HashMap<String, MutableSet<Int>>(indexed.size * 4)

        for (candidate in indexed) {
            val candidateTokens = candidate.vector.keys
            val candidateBucketIds = HashSet<Int>()
            for (token in candidateTokens) {
                tokenToBuckets[token]?.let { candidateBucketIds.addAll(it) }
            }

            var bestBucketIdx = -1
            var bestScore = 0.0

            for (bucketIdx in candidateBucketIds) {
                val bucket = buckets[bucketIdx]
                var matchedInBucket = false
                var bucketMaxSim = 0.0
                for (member in bucket) {
                    val timeDiff = abs(candidate.article.pubDateMillis - member.article.pubDateMillis)
                    if (timeDiff > windowMillis) continue

                    val cos = TextTokenizer.cosineSimilarity(candidate.vector, member.vector)
                    val jac = TextTokenizer.jaccardSimilarity(candidate.titleTokens, member.titleTokens)
                    if (cos >= COSINE_THRESHOLD || jac >= JACCARD_THRESHOLD) {
                        matchedInBucket = true
                        val sim = max(cos, jac)
                        if (sim > bucketMaxSim) bucketMaxSim = sim
                    }
                }
                if (matchedInBucket && bucketMaxSim > bestScore) {
                    bestScore = bucketMaxSim
                    bestBucketIdx = bucketIdx
                }
            }

            val assignedBucketIdx = if (bestBucketIdx >= 0) {
                buckets[bestBucketIdx].add(candidate)
                bestBucketIdx
            } else {
                val newIdx = buckets.size
                buckets.add(mutableListOf(candidate))
                newIdx
            }

            for (token in candidateTokens) {
                tokenToBuckets.getOrPut(token) { HashSet() }.add(assignedBucketIdx)
            }
        }

        val built = buckets.map { bucket ->
            buildCluster(bucket.map { it.article }, feedsById, feedAffinities, nowMillis)
        }.sortedByDescending { it.topStoryScore }

        // 1. Deduplicate repetitive template spam per source (e.g. 15 "Clima en ..." cards from one outlet)
        val seenFeedTemplates = HashSet<String>()
        val deduped = built.filter { cluster ->
            val titleLower = cluster.primaryArticle.title.trim().lowercase()
            val templateKey = TEMPLATE_PREFIXES.firstOrNull { titleLower.startsWith(it) }
            if (templateKey == null) {
                true
            } else {
                seenFeedTemplates.add("${cluster.primaryArticle.feedId}:$templateKey")
            }
        }

        // 2. Anti-saturation greedy re-rank so one outlet never chains many cards consecutively
        val remaining = deduped.toMutableList()
        val result = ArrayList<StoryCluster>(deduped.size)
        val recentFeedIds = ArrayDeque<Int>()
        while (remaining.isNotEmpty()) {
            var bestIdx = 0
            var bestAdjusted = Double.NEGATIVE_INFINITY
            val scanLimit = remaining.size.coerceAtMost(40)
            for (i in 0 until scanLimit) {
                val c = remaining[i]
                val fid = c.primaryArticle.feedId
                val repeats = recentFeedIds.count { it == fid }
                val adjusted = c.topStoryScore - repeats * 0.9
                if (adjusted > bestAdjusted) {
                    bestAdjusted = adjusted
                    bestIdx = i
                }
            }
            val chosen = remaining.removeAt(bestIdx)
            result.add(chosen)
            recentFeedIds.addLast(chosen.primaryArticle.feedId)
            if (recentFeedIds.size > 4) recentFeedIds.removeFirst()
        }
        return result
    }

    private val TEMPLATE_PREFIXES = listOf(
        "clima en ",
        "el clima en ",
        "pronóstico del tiempo",
        "pronostico del tiempo",
        "horóscopo ",
        "horoscopo ",
        "hoy no circula",
        "precio del dólar",
        "precio del dolar",
        "así amaneció el dólar",
        "asi amanecio el dolar",
        "tipo de cambio"
    )

    private fun buildCluster(
        members: List<ArticleEntity>,
        feedsById: Map<Int, FeedEntity>,
        feedAffinities: Map<Int, Double>,
        nowMillis: Long
    ): StoryCluster {
        val primary = members.maxWithOrNull(
            compareBy<ArticleEntity> { article ->
                val affinity = (feedAffinities[article.feedId] ?: 0.0) * 2.0
                val imageBonus = if (!article.imageUrl.isNullOrBlank()) 0.5 else 0.0
                val descBonus = if (!article.description.isNullOrBlank()) 0.3 else 0.0
                val ageHours = if (article.pubDateMillis > 0L) {
                    max(0.0, (nowMillis - article.pubDateMillis) / MILLIS_PER_HOUR.toDouble())
                } else {
                    24.0
                }
                val recencyBonus = 0.5 * exp(-ageHours / 24.0)
                affinity + imageBonus + descBonus + recencyBonus
            }.thenBy { it.pubDateMillis }
        ) ?: members.first()

        val related = members
            .filter { it !== primary }
            .sortedByDescending { it.pubDateMillis }

        val distinctFeedCount = members.map { it.feedId }.distinct().size
        val countries = members
            .mapNotNull { feedsById[it.feedId]?.country?.takeIf { c -> c.isNotBlank() } }
            .toSet()
        val editorialLines = members
            .mapNotNull { feedsById[it.feedId]?.editorialLine }
            .toSet()

        val latestPubMillis = members.maxOf { it.pubDateMillis }
        val consensus = ln(1.0 + distinctFeedCount) * 2.5
        val ageHours = if (latestPubMillis > 0L) {
            max(0.0, (nowMillis - latestPubMillis) / MILLIS_PER_HOUR.toDouble())
        } else {
            24.0
        }
        val recencyDecay = exp(-ageHours / 18.0)
        val nonUnknownEditorialCount = editorialLines.count { it != EditorialLine.UNKNOWN }
        val diversityBonus =
            (if (countries.size > 1) 0.3 else 0.0) +
                (if (nonUnknownEditorialCount > 1) 0.2 else 0.0)
        val topStoryScore = (consensus + diversityBonus) * recencyDecay

        val clusterId = "cluster_${primary.id}_${primary.link.hashCode()}"
        val defaultReasons = if (distinctFeedCount > 1) {
            listOf("$distinctFeedCount sources")
        } else {
            emptyList()
        }

        return StoryCluster(
            id = clusterId,
            primaryArticle = primary,
            relatedArticles = related,
            distinctFeedCount = distinctFeedCount,
            countries = countries,
            editorialLines = editorialLines,
            topStoryScore = topStoryScore,
            forYouScore = topStoryScore,
            reasons = defaultReasons,
            ruleState = RuleState.NEUTRAL
        )
    }
}
