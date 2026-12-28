package com.museovirtualnacional.strogoff.domain.recommendation

import com.museovirtualnacional.strogoff.data.local.entity.ArticleEntity
import com.museovirtualnacional.strogoff.data.local.entity.EditorialLine
import com.museovirtualnacional.strogoff.data.repository.SuggestedFeed
import java.util.Locale

enum class RuleState {
    LIKED,
    NEUTRAL,
    DISLIKED
}

enum class FeedFocusMode {
    FOCUS,
    BALANCED,
    ALL;

    fun toKey(): String = name.lowercase(Locale.ROOT)

    companion object {
        fun fromKey(key: String): FeedFocusMode {
            return when (key.trim().uppercase(Locale.ROOT)) {
                "FOCUS" -> FOCUS
                "ALL" -> ALL
                else -> BALANCED
            }
        }
    }
}

data class StoryCluster(
    val id: String,
    val primaryArticle: ArticleEntity,
    val relatedArticles: List<ArticleEntity>,
    val distinctFeedCount: Int,
    val countries: Set<String>,
    val editorialLines: Set<EditorialLine>,
    val topStoryScore: Double,
    val forYouScore: Double = 0.0,
    val reasons: List<String> = emptyList(),
    val ruleState: RuleState = RuleState.NEUTRAL
)

data class UserProfile(
    val termWeights: Map<String, Double>,
    val feedAffinities: Map<Int, Double>,
    val categoryAffinities: Map<String, Double>,
    val countryDistribution: Map<String, Double>,
    val editorialDistribution: Map<EditorialLine, Double>,
    val topTopics: List<String>,
    val totalInteractions: Int
) {
    companion object {
        val EMPTY = UserProfile(
            termWeights = emptyMap(),
            feedAffinities = emptyMap(),
            categoryAffinities = emptyMap(),
            countryDistribution = emptyMap(),
            editorialDistribution = emptyMap(),
            topTopics = emptyList(),
            totalInteractions = 0
        )
    }
}

data class SourceRecommendation(
    val feed: SuggestedFeed,
    val score: Double,
    val reason: String,
    val isPerspectiveDiversity: Boolean,
    val sampleMatchedHeadlines: List<String> = emptyList()
)
