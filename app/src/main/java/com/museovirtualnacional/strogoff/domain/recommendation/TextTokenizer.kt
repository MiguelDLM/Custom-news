package com.museovirtualnacional.strogoff.domain.recommendation

import java.text.Normalizer
import java.util.Locale
import kotlin.math.ln
import kotlin.math.sqrt

object TextTokenizer {

    private val HTML_TAG_REGEX = Regex("<[^>]*>")
    private val HTML_ENTITY_REGEX = Regex("&[a-zA-Z0-9#]+;")
    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")

    private val STOPWORDS: Set<String> = setOf(
        // Spanish function words (diacritics stripped)
        "los", "las", "del", "con", "por", "para", "una", "uno", "unos", "unas",
        "que", "como", "pero", "mas", "sus", "les", "nos", "este", "esta", "esto",
        "estos", "estas", "ese", "esa", "eso", "esos", "esas", "aquel", "aquella",
        "aquellos", "aquellas", "entre", "sobre", "tras", "hacia", "hasta", "desde",
        "donde", "cuando", "quien", "quienes", "cual", "cuales", "muy", "tambien",
        "solo", "sin", "son", "fue", "ser", "era", "eran", "han", "hay", "tiene",
        "tienen", "puede", "pueden", "todo", "toda", "todos", "todas", "otro", "otra",
        "otros", "otras", "mismo", "misma", "mismos", "mismas", "cada", "asi", "bien",
        "aqui", "alli", "despues", "antes", "durante", "segun", "contra", "bajo",
        "ante", "sino", "porque", "aunque", "mientras", "dos", "tres", "anos", "ano",
        "dia", "dias", "hoy", "ayer", "nuevo", "nueva", "nuevos", "nuevas", "parte",
        "vez", "hacer", "hace", "dijo", "dice", "casi", "pues", "sido", "esta",
        "estan", "estaba", "sera", "seran", "habia", "hubo", "tener", "tuvo", "van",
        "mas", "menos", "nada", "algo", "algun", "alguna", "algunos", "algunas",
        "ningun", "ninguna", "tanto", "tanta", "tantos", "tantas", "mucho", "mucha",
        "muchos", "muchas", "poco", "poca", "pocos", "pocas", "gran", "grande",
        "grandes", "primer", "primera", "primero", "segundo", "tercer", "mayor",
        "menor", "mejor", "peor", "sobre", "traves", "junto", "dentro", "fuera",
        // English function words
        "the", "and", "for", "that", "with", "this", "from", "are", "was", "were",
        "been", "have", "has", "had", "not", "but", "they", "their", "them", "she",
        "her", "his", "him", "its", "you", "your", "our", "who", "whom", "whose",
        "which", "what", "when", "where", "why", "how", "all", "any", "both", "each",
        "few", "more", "most", "other", "some", "such", "into", "onto", "over",
        "under", "above", "below", "between", "through", "during", "before", "after",
        "about", "against", "out", "off", "down", "just", "only", "very", "can",
        "will", "would", "could", "should", "may", "might", "must", "shall", "than",
        "then", "there", "here", "these", "those", "also", "now", "new", "one",
        "two", "three", "said", "says", "say", "get", "got", "make", "made", "like",
        "back", "even", "still", "way", "many", "much", "well", "being", "while",
        "because", "since", "until", "does", "did", "dont", "cant", "wont", "isnt",
        "arent", "wasnt", "werent", "hasnt", "havent", "hadnt", "didnt", "doesnt",
        "couldnt", "wouldnt", "shouldnt", "year", "years", "day", "days", "today",
        "first", "last", "next", "time", "people", "work", "world",
        // News and web boilerplate
        "http", "https", "www", "com", "org", "net", "html", "htm", "php", "amp",
        "rss", "feed", "read", "leer", "ver", "click", "foto", "video", "imagen",
        "noticia", "noticias", "news", "article", "story", "update", "breaking",
        "live", "watch", "listen", "share", "subscribe", "continuar", "leyendo",
        "fuente", "via", "post", "posts", "link"
    )

    fun normalizePlainText(text: String): String {
        if (text.isBlank()) return ""
        val withoutHtml = text
            .replace(HTML_TAG_REGEX, " ")
            .replace(HTML_ENTITY_REGEX, " ")
        val decomposed = Normalizer.normalize(withoutHtml, Normalizer.Form.NFD)
        return decomposed
            .replace(DIACRITICS_REGEX, "")
            .lowercase(Locale.ROOT)
    }

    fun normalizeAndTokenize(text: String): List<String> {
        val normalized = normalizePlainText(text)
        if (normalized.isEmpty()) return emptyList()
        return normalized
            .split(NON_ALNUM_REGEX)
            .filter { token -> token.length >= 3 && token !in STOPWORDS }
    }

    fun extractTopKeywords(
        title: String,
        description: String? = null,
        maxCount: Int = 5
    ): List<String> {
        if (maxCount <= 0) return emptyList()
        val weights = LinkedHashMap<String, Double>()
        for (token in normalizeAndTokenize(title)) {
            weights[token] = (weights[token] ?: 0.0) + 2.0
        }
        if (!description.isNullOrBlank()) {
            for (token in normalizeAndTokenize(description)) {
                weights[token] = (weights[token] ?: 0.0) + 1.0
            }
        }
        return weights.entries
            .sortedByDescending { it.value }
            .take(maxCount)
            .map { it.key }
    }

    fun computeTfIdfVectors(docs: Map<Long, List<String>>): Map<Long, Map<String, Double>> {
        if (docs.isEmpty()) return emptyMap()
        val docCount = docs.size.toDouble()
        val documentFrequency = HashMap<String, Int>()
        for (tokens in docs.values) {
            for (term in tokens.toSet()) {
                documentFrequency[term] = (documentFrequency[term] ?: 0) + 1
            }
        }

        val vectors = HashMap<Long, Map<String, Double>>(docs.size)
        for ((docId, tokens) in docs) {
            if (tokens.isEmpty()) {
                vectors[docId] = emptyMap()
                continue
            }
            val termFreq = HashMap<String, Int>()
            for (token in tokens) {
                termFreq[token] = (termFreq[token] ?: 0) + 1
            }

            val raw = HashMap<String, Double>(termFreq.size)
            var sumSq = 0.0
            for ((term, count) in termFreq) {
                val df = documentFrequency[term] ?: 1
                // Smooth IDF ensures shared terms remain positive even in small corpora (e.g. N=2)
                val idf = ln((docCount + 1.0) / (df + 1.0)) + 1.0
                val weight = count.toDouble() * idf
                raw[term] = weight
                sumSq += weight * weight
            }

            val norm = sqrt(sumSq)
            if (norm > 0.0) {
                val normalized = HashMap<String, Double>(raw.size)
                for ((term, weight) in raw) {
                    normalized[term] = weight / norm
                }
                vectors[docId] = normalized
            } else {
                vectors[docId] = emptyMap()
            }
        }
        return vectors
    }

    fun computeTermVector(tokens: List<String>): Map<String, Double> {
        if (tokens.isEmpty()) return emptyMap()
        val counts = HashMap<String, Double>()
        for (token in tokens) {
            counts[token] = (counts[token] ?: 0.0) + 1.0
        }
        var sumSq = 0.0
        for (value in counts.values) {
            sumSq += value * value
        }
        val norm = sqrt(sumSq)
        if (norm <= 0.0) return emptyMap()
        val normalized = HashMap<String, Double>(counts.size)
        for ((term, value) in counts) {
            normalized[term] = value / norm
        }
        return normalized
    }

    fun cosineSimilarity(a: Map<String, Double>, b: Map<String, Double>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val (smaller, larger) = if (a.size <= b.size) a to b else b to a
        var dot = 0.0
        for ((term, weightA) in smaller) {
            val weightB = larger[term] ?: continue
            dot += weightA * weightB
        }
        if (dot == 0.0) return 0.0
        var normA = 0.0
        for (v in a.values) normA += v * v
        var normB = 0.0
        for (v in b.values) normB += v * v
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom > 0.0) dot / denom else 0.0
    }

    fun jaccardSimilarity(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val (smaller, larger) = if (a.size <= b.size) a to b else b to a
        var intersection = 0
        for (item in smaller) {
            if (item in larger) intersection++
        }
        val union = a.size + b.size - intersection
        return if (union > 0) intersection.toDouble() / union.toDouble() else 0.0
    }
}
