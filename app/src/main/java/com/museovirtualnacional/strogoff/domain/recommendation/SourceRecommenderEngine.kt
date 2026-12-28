package com.museovirtualnacional.strogoff.domain.recommendation

import com.museovirtualnacional.strogoff.data.local.entity.ArticleEntity
import com.museovirtualnacional.strogoff.data.local.entity.FeedEntity
import com.museovirtualnacional.strogoff.data.repository.SuggestedFeed
import com.museovirtualnacional.strogoff.domain.model.Article
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

object SourceRecommenderEngine {

    private const val WIRE_JACCARD_THRESHOLD = 0.55
    private const val WIRE_REDUNDANCY_LIMIT = 0.60
    private const val WIRE_PENALTY_FACTOR = 0.30

    fun selectCandidates(
        allSuggested: List<SuggestedFeed>,
        subscribedFeeds: List<FeedEntity>,
        brokenUrls: Set<String>,
        profile: UserProfile,
        maxCandidates: Int = 20
    ): List<SourceRecommendation> {
        if (allSuggested.isEmpty() || maxCandidates <= 0) return emptyList()

        val excludedUrls = HashSet<String>(subscribedFeeds.size + brokenUrls.size)
        subscribedFeeds.forEach { excludedUrls.add(normalizeUrl(it.url)) }
        brokenUrls.forEach { excludedUrls.add(normalizeUrl(it)) }

        val subscribedCategories = subscribedFeeds
            .flatMap { it.categories }
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .toSet()

        val profileCategoriesLower = profile.categoryAffinities
            .mapKeys { it.key.trim().lowercase(Locale.ROOT) }

        val positiveTerms = profile.termWeights.filterValues { it > 0.0 }

        val topCountries = HashSet<String>()
        profile.countryDistribution.entries
            .sortedByDescending { it.value }
            .take(2)
            .forEach { if (it.key.isNotBlank()) topCountries.add(it.key.uppercase(Locale.ROOT)) }
        if (topCountries.isEmpty()) {
            subscribedFeeds
                .map { it.country.trim().uppercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedByDescending { it.value }
                .take(2)
                .forEach { topCountries.add(it.key) }
        }

        data class ScoredCandidate(
            val feed: SuggestedFeed,
            val normalizedUrl: String,
            val regularScore: Double,
            val diversityScore: Double,
            val isDiversityEligible: Boolean,
            val regularReason: String,
            val diversityReason: String
        )

        val seenUrls = HashSet<String>()
        val scored = ArrayList<ScoredCandidate>()

        for (candidate in allSuggested) {
            val normUrl = normalizeUrl(candidate.url)
            if (normUrl.isEmpty() || normUrl in excludedUrls || !seenUrls.add(normUrl)) continue

            var bestCategoryScore = 0.0
            var matchedCategory: String? = null
            for (cat in candidate.categories) {
                val lower = cat.trim().lowercase(Locale.ROOT)
                if (lower.isEmpty()) continue
                val profileAff = max(0.0, profileCategoriesLower[lower] ?: 0.0)
                val subBonus = if (lower in subscribedCategories) 0.35 else 0.0
                val catScore = min(1.0, profileAff + subBonus)
                if (catScore > bestCategoryScore) {
                    bestCategoryScore = catScore
                    matchedCategory = cat.trim()
                }
            }

            val candidateTokens = TextTokenizer.normalizeAndTokenize("${candidate.title} ${candidate.url}")
            val candidateVec = TextTokenizer.computeTermVector(candidateTokens)
            val tokenSim = TextTokenizer.cosineSimilarity(candidateVec, positiveTerms)
            val matchedTerm = candidateTokens
                .distinct()
                .mapNotNull { t -> positiveTerms[t]?.let { t to it } }
                .maxByOrNull { it.second }
                ?.first

            val candidateCountryUpper = candidate.country.trim().uppercase(Locale.ROOT)
            val countryPref = profile.countryDistribution.entries
                .firstOrNull { it.key.equals(candidate.country, ignoreCase = true) }
                ?.value
                ?: if (candidateCountryUpper in topCountries) 0.25 else 0.0

            val regularScore = 0.45 * bestCategoryScore +
                0.35 * tokenSim +
                0.20 * countryPref +
                0.05

            val isDiversityEligible = candidateCountryUpper.isNotEmpty() &&
                topCountries.isNotEmpty() &&
                candidateCountryUpper !in topCountries &&
                (bestCategoryScore > 0.0 || tokenSim > 0.0)

            val diversityScore = 0.55 * bestCategoryScore + 0.45 * tokenSim + 0.15

            val regularReason = when {
                matchedTerm != null && tokenSim >= 0.10 -> "Matches '$matchedTerm'"
                matchedCategory != null && bestCategoryScore > 0.0 -> "Matches $matchedCategory"
                candidate.country.isNotBlank() -> "Popular in ${candidate.country}"
                else -> "Suggested source"
            }

            val diversityReason = when {
                matchedCategory != null -> "${candidate.country} perspective on $matchedCategory"
                matchedTerm != null -> "${candidate.country} perspective on '$matchedTerm'"
                else -> "International perspective (${candidate.country})"
            }

            scored.add(
                ScoredCandidate(
                    feed = candidate,
                    normalizedUrl = normUrl,
                    regularScore = regularScore,
                    diversityScore = diversityScore,
                    isDiversityEligible = isDiversityEligible,
                    regularReason = regularReason,
                    diversityReason = diversityReason
                )
            )
        }

        if (scored.isEmpty()) return emptyList()

        val targetTotal = min(maxCandidates, scored.size)
        val diversityTarget = if (targetTotal >= 4) {
            max(1, (targetTotal * 0.25).toInt())
        } else {
            0
        }

        val selectedUrls = HashSet<String>()
        val selected = ArrayList<SourceRecommendation>(targetTotal)

        // Reserve ~25% of slots for perspective diversity
        if (diversityTarget > 0) {
            val diversityPicks = scored
                .filter { it.isDiversityEligible }
                .sortedByDescending { it.diversityScore }
                .take(diversityTarget)
            for (pick in diversityPicks) {
                selectedUrls.add(pick.normalizedUrl)
                selected.add(
                    SourceRecommendation(
                        feed = pick.feed,
                        score = pick.diversityScore,
                        reason = pick.diversityReason,
                        isPerspectiveDiversity = true
                    )
                )
            }
        }

        // Fill remaining slots with top regular candidates
        val remainingSlots = targetTotal - selected.size
        if (remainingSlots > 0) {
            val regularPicks = scored
                .filter { it.normalizedUrl !in selectedUrls }
                .sortedByDescending { it.regularScore }
                .take(remainingSlots)
            for (pick in regularPicks) {
                selectedUrls.add(pick.normalizedUrl)
                selected.add(
                    SourceRecommendation(
                        feed = pick.feed,
                        score = pick.regularScore,
                        reason = pick.regularReason,
                        isPerspectiveDiversity = false
                    )
                )
            }
        }

        return selected.sortedByDescending { it.score }
    }

    fun rerankWithFetchedHeadlines(
        candidates: List<SourceRecommendation>,
        fetchedHeadlinesByUrl: Map<String, List<Article>>,
        existingRecentArticles: List<ArticleEntity>,
        profile: UserProfile,
        maxResults: Int = 12
    ): List<SourceRecommendation> {
        if (candidates.isEmpty() || maxResults <= 0) return emptyList()

        val positiveProfile = profile.termWeights.filterValues { it > 0.0 }
        val existingTitleTokenSets = existingRecentArticles
            .map { TextTokenizer.normalizeAndTokenize(it.title).toSet() }
            .filter { it.isNotEmpty() }

        val headlinesByNormalizedUrl = HashMap<String, List<Article>>(fetchedHeadlinesByUrl.size)
        for ((url, list) in fetchedHeadlinesByUrl) {
            headlinesByNormalizedUrl[normalizeUrl(url)] = list
        }

        return candidates.map { candidate ->
            val headlines = fetchedHeadlinesByUrl[candidate.feed.url]
                ?: headlinesByNormalizedUrl[normalizeUrl(candidate.feed.url)]

            if (headlines.isNullOrEmpty()) {
                candidate
            } else {
                var redundantCount = 0
                val scoredHeadlines = ArrayList<Pair<String, Double>>(headlines.size)

                for (article in headlines) {
                    val tokens = TextTokenizer.normalizeAndTokenize(
                        "${article.title} ${(article.description ?: "").take(160)}"
                    )
                    val vec = TextTokenizer.computeTermVector(tokens)
                    val sim = TextTokenizer.cosineSimilarity(vec, positiveProfile)
                    scoredHeadlines.add(article.title to sim)

                    if (existingTitleTokenSets.isNotEmpty()) {
                        val titleSet = TextTokenizer.normalizeAndTokenize(article.title).toSet()
                        if (titleSet.isNotEmpty()) {
                            val isRedundant = existingTitleTokenSets.any { existingSet ->
                                TextTokenizer.jaccardSimilarity(titleSet, existingSet) >= WIRE_JACCARD_THRESHOLD
                            }
                            if (isRedundant) redundantCount++
                        }
                    }
                }

                val avgSim = scoredHeadlines.map { it.second }.average()
                val maxSim = scoredHeadlines.maxOfOrNull { it.second } ?: 0.0
                val headlineScore = 0.50 * avgSim + 0.50 * maxSim

                var finalScore = candidate.score * 0.50 + headlineScore
                val redundancyRatio = redundantCount.toDouble() / headlines.size.toDouble()
                if (redundancyRatio > WIRE_REDUNDANCY_LIMIT) {
                    finalScore *= WIRE_PENALTY_FACTOR
                }

                val sampleMatched = scoredHeadlines
                    .sortedByDescending { it.second }
                    .map { it.first }
                    .distinct()
                    .take(2)

                candidate.copy(
                    score = finalScore,
                    sampleMatchedHeadlines = sampleMatched
                )
            }
        }
            .sortedByDescending { it.score }
            .take(maxResults)
    }

    internal fun normalizeUrl(url: String): String {
        return url.trim()
            .lowercase(Locale.ROOT)
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .trimEnd('/')
    }
}
