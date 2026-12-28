package com.museovirtualnacional.strogoff.util

object KeywordMatcher {
    fun compileWithLabels(keywords: Set<String>): List<Pair<String, Regex>> =
        keywords
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { kw -> kw to Regex("\\b${Regex.escape(kw)}\\b", RegexOption.IGNORE_CASE) }
            .toList()

    fun compilePatterns(keywords: Set<String>): List<Regex> =
        compileWithLabels(keywords).map { it.second }
}
