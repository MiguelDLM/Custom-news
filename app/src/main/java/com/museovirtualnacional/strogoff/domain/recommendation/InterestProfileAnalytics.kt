package com.museovirtualnacional.strogoff.domain.recommendation

import com.museovirtualnacional.strogoff.data.local.entity.ArticleEntity
import com.museovirtualnacional.strogoff.data.local.entity.ExplicitRuleEntity
import com.museovirtualnacional.strogoff.data.local.entity.FeedEntity
import com.museovirtualnacional.strogoff.data.local.entity.InteractionEventEntity
import java.util.Locale
import kotlin.math.max

data class CategoryRadarSlice(
    val category: String,
    val interestNorm: Float,
    val readNorm: Float
)

data class CategorySegment(
    val categoryGroup: String,
    val fraction: Float
)

data class SourceCategoryBreakdown(
    val feedId: Int,
    val title: String,
    val totalWeight: Double,
    val shareFraction: Float,
    val segments: List<CategorySegment>
)

data class TopicSignalBreakdown(
    val topic: String,
    val score: Double,
    val readFraction: Float,
    val engagementFraction: Float
)

data class CountrySignalBreakdown(
    val country: String,
    val total: Int,
    val readCount: Int,
    val likeCount: Int,
    val saveCount: Int,
    val dislikeCount: Int
)

data class InterestProfileSnapshot(
    val totalSignals: Int = 0,
    val categoryRadar: List<CategoryRadarSlice> = emptyList(),
    val sourcesByCategory: List<SourceCategoryBreakdown> = emptyList(),
    val interestedTopics: List<TopicSignalBreakdown> = emptyList(),
    val mutedTopics: List<String> = emptyList(),
    val countriesBySignal: List<CountrySignalBreakdown> = emptyList()
)

object InterestProfileAnalytics {

    const val GROUP_SCIENCE = "SCIENCE"
    const val GROUP_TECH = "TECH"
    const val GROUP_ECONOMY = "ECONOMY"
    const val GROUP_POLITICS = "POLITICS"
    const val GROUP_OTHER = "OTHER"

    fun normalizeCategoryGroup(raw: String): String {
        val lower = raw.trim().lowercase(Locale.ROOT)
        return when {
            lower.contains("scien") || lower.contains("cienc") || lower.contains("health") || lower.contains("salud") -> GROUP_SCIENCE
            lower.contains("tech") || lower.contains("tecn") -> GROUP_TECH
            lower.contains("econ") || lower.contains("finan") || lower.contains("busin") || lower.contains("negoc") -> GROUP_ECONOMY
            lower.contains("pol") || lower.contains("world") || lower.contains("mundo") || lower.contains("nacion") -> GROUP_POLITICS
            else -> GROUP_OTHER
        }
    }

    private val DISPLAY_TOPIC_STOPWORDS = setOf(
        // Spanish journalistic/generic words
        "ataque", "ataques", "nuevo", "nueva", "nuevos", "nuevas", "dice", "dicen",
        "tras", "hace", "año", "años", "mes", "meses", "día", "días", "semana", "hora", "horas",
        "hoy", "ayer", "mañana", "ahora", "antes", "después", "desde", "hasta", "contra",
        "sobre", "entre", "según", "bajo", "hacia", "como", "cómo", "cuándo", "dónde", "quién",
        "este", "esta", "estos", "estas", "ese", "esa", "esos", "esas", "todo", "todos",
        "toda", "todas", "otro", "otra", "otros", "otras", "mismo", "misma", "algo", "nada",
        "pero", "para", "porque", "también", "solo", "sólo", "muy", "más", "menos", "mayor",
        "mejor", "peor", "gran", "grande", "primer", "primera", "primero", "última", "último",
        "últimas", "últimos", "parte", "caso", "casos", "forma", "modo", "vida", "mundo",
        "país", "países", "gobierno", "noticia", "noticias", "reportan", "reporta",
        "confirma", "confirman", "anuncia", "anuncian", "pide", "piden", "busca", "buscan",
        "deja", "dejan", "llega", "llegan", "sale", "salen", "abre", "cierra", "sube", "baja",
        "cae", "puede", "pueden", "será", "serán", "están", "está", "tiene", "tienen",
        "hizo", "hacer", "van", "vas", "fue", "fueron", "sido", "son", "hay", "ver",
        "video", "foto", "fotos", "envivo", "vivo", "resumen", "especial", "clave",
        "millones", "mil", "ciento", "porciento", "personas", "gente", "estado", "estados",
        "unido", "unidos", "unida", "unidas", "nacional", "internacional", "general",
        // Common headline verbs (never meaningful standalone topics)
        "rompe", "rompen", "arremete", "arremeten", "explota", "estalla", "lanza", "lanzan",
        "advierte", "advierten", "revela", "revelan", "acusa", "acusan", "exige", "exigen",
        "niega", "niegan", "promete", "prometen", "propone", "proponen", "aprueba", "aprueban",
        "rechaza", "rechazan", "frena", "frenan", "logra", "logran", "pierde", "pierden",
        "gana", "ganan", "marca", "marcan", "alcanza", "alcanzan", "enfrenta", "enfrentan",
        "critica", "critican", "responde", "responden", "defiende", "defienden", "celebra",
        "lamenta", "prepara", "preparan", "inicia", "inician", "termina", "terminan",
        "queda", "quedan", "vuelve", "vuelven", "llama", "llaman", "evita", "evitan",
        "causa", "causan", "genera", "generan", "provoca", "provocan", "alerta", "alertan",
        "toma", "toman", "pone", "ponen", "sigue", "siguen", "hace", "hacen", "quiere",
        "quieren", "debe", "deben", "afirma", "afirman", "asegura", "aseguran", "señala",
        "señalan", "indica", "indican", "destaca", "destacan", "explica", "explican",
        "cuenta", "cuentan", "muestra", "muestran", "presenta", "presentan", "envía",
        "envían", "recibe", "reciben", "cambia", "cambian", "mantiene", "mantienen",
        "recorta", "recortan", "aumenta", "aumentan", "reduce", "reducen", "ordena",
        "arresta", "detiene", "detienen", "libera", "liberan", "descarta", "descartan",
        "clima", "pronóstico", "pronostico", "tiempo",
        // English journalistic/generic words & verbs
        "the", "and", "for", "with", "that", "this", "from", "into", "over", "after",
        "before", "about", "more", "less", "than", "then", "when", "where", "what", "which",
        "will", "would", "could", "should", "have", "has", "had", "been", "being", "were",
        "they", "their", "them", "your", "ours", "says", "said", "new", "year", "years",
        "day", "days", "week", "news", "breaking", "update", "report", "reports", "attack",
        "live", "video", "watch", "first", "last", "next", "back", "amid", "near", "still",
        "united", "states", "world", "just", "now", "how", "why", "who", "you",
        "slams", "blasts", "breaks", "warns", "reveals", "denies", "claims", "accuses",
        "urges", "launches", "faces", "hits", "wins", "loses", "drops", "rises", "falls",
        "shows", "sends", "calls", "keeps", "makes", "takes", "gives"
    )

    private val CAPITALIZED_PHRASE_REGEX = Regex(
        """\b([A-ZÁÉÍÓÚÑ][a-záéíóúñ]+(?:\s+(?:de|del|la|las|los|y)?\s*[A-ZÁÉÍÓÚÑ][a-záéíóúñ]+){1,2})\b"""
    )

    private val SINGLE_PROPER_NOUN_REGEX = Regex(
        """\b([A-ZÁÉÍÓÚÑ][a-záéíóúñA-ZÁÉÍÓÚÑ]{2,})\b"""
    )

    /**
     * Extracts readable display topics:
     * 1. Multi-word capitalized phrases (e.g. "Estados Unidos", "Donald Trump").
     * 2. Mid-sentence capitalized proper nouns (e.g. "Cuba", "México", "NASA").
     * 3. Filtered lowercase nouns only as a last fallback, skipping generic headline verbs.
     */
    internal fun extractDisplayTopics(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val results = linkedSetOf<String>()
        val consumedTokens = HashSet<String>()

        // 1. Multi-word capitalized phrases (named entities / real topics)
        for (match in CAPITALIZED_PHRASE_REGEX.findAll(text)) {
            var words = match.value.trim().replace(Regex("\\s+"), " ").split(' ')
            // Strip a sentence-initial stopword/verb (e.g. "Arremete Cuba" -> "Cuba")
            while (words.size > 1 && words.first().lowercase(Locale.ROOT) in DISPLAY_TOPIC_STOPWORDS &&
                !(words.first().lowercase(Locale.ROOT) == "estados" && words.getOrNull(1)?.lowercase(Locale.ROOT) == "unidos")
            ) {
                words = words.drop(1)
            }
            val phrase = words.joinToString(" ")
            val lowerWords = words.map { it.lowercase(Locale.ROOT) }
            if (words.size in 2..3 && phrase.length in 5..32) {
                if (lowerWords.first() !in setOf("de", "del", "la", "las", "los", "y", "en", "el", "un", "una")) {
                    results.add(phrase)
                    lowerWords.forEach { consumedTokens.add(it) }
                }
            } else if (words.size == 1 && phrase.length >= 3 && lowerWords.first() !in DISPLAY_TOPIC_STOPWORDS) {
                results.add(phrase)
                consumedTokens.add(lowerWords.first())
            }
        }

        // 2. Single capitalized proper nouns (skipping position 0 to avoid sentence-initial verbs)
        for (match in SINGLE_PROPER_NOUN_REGEX.findAll(text)) {
            if (match.range.first == 0) continue
            val word = match.value.trim()
            val lower = word.lowercase(Locale.ROOT)
            if (lower in consumedTokens) continue
            if (lower in DISPLAY_TOPIC_STOPWORDS) continue
            if (lower.length < 3) continue
            results.add(word)
            consumedTokens.add(lower)
        }

        // 3. Fallback to remaining non-stopword tokens only if we found very few entities
        if (results.size < 2) {
            val singleTokens = TextTokenizer.normalizeAndTokenize(text).distinct()
            for (token in singleTokens) {
                val lower = token.lowercase(Locale.ROOT)
                if (lower.length < 4) continue
                if (lower in consumedTokens) continue
                if (lower in DISPLAY_TOPIC_STOPWORDS) continue
                if (lower.all { it.isDigit() }) continue
                results.add(lower.replaceFirstChar { it.titlecase(Locale.getDefault()) })
                if (results.size >= 3) break
            }
        }

        return results.toList().take(5)
    }

    fun build(
        events: List<InteractionEventEntity>,
        articlesById: Map<Long, ArticleEntity>,
        feedsById: Map<Int, FeedEntity>,
        whitelist: Set<String>,
        blacklist: Set<String>,
        explicitRules: List<ExplicitRuleEntity>
    ): InterestProfileSnapshot {
        val categoryInterest = HashMap<String, Double>()
        val categoryReads = HashMap<String, Double>()

        val sourceTotals = HashMap<Int, Double>()
        val sourceCatCounts = HashMap<Int, HashMap<String, Double>>()

        val topicReads = HashMap<String, Double>()
        val topicEngagement = HashMap<String, Double>()

        val countryReads = HashMap<String, Int>()
        val countryLikes = HashMap<String, Int>()
        val countrySaves = HashMap<String, Int>()
        val countryDislikes = HashMap<String, Int>()

        for (event in events) {
            val type = event.eventType.uppercase(Locale.ROOT)
            val article = event.articleId?.let { articlesById[it] }
            val feedId = event.feedId ?: article?.feedId
            val feed = feedId?.let { feedsById[it] }
            val category = article?.category?.takeIf { it.isNotBlank() }
                ?: feed?.categories?.firstOrNull()?.takeIf { it.isNotBlank() }
                ?: "General"
            val country = feed?.country?.takeIf { it.isNotBlank() }?.uppercase(Locale.ROOT) ?: "INT"

            val isRead = type == "READ" || type == "OPEN"
            val isLike = type == "LIKE" || type == "BOOST_TOPIC"
            val isSave = type == "SAVE" || type == "SHARE"
            val isDislike = type == "DISLIKE" || type == "HIDE" || type == "MUTE_TOPIC"

            if (isRead) {
                categoryReads[category] = (categoryReads[category] ?: 0.0) + if (type == "READ") 1.5 else 0.5
                countryReads[country] = (countryReads[country] ?: 0) + 1
            } else if (isLike || isSave) {
                val w = if (type == "SAVE" || type == "SHARE") 2.0 else 1.5
                categoryInterest[category] = (categoryInterest[category] ?: 0.0) + w
                if (isSave) {
                    countrySaves[country] = (countrySaves[country] ?: 0) + 1
                } else {
                    countryLikes[country] = (countryLikes[country] ?: 0) + 1
                }
            } else if (isDislike) {
                countryDislikes[country] = (countryDislikes[country] ?: 0) + 1
            }

            // Source x Category breakdown (only positive/read engagement)
            if (feedId != null && feed != null && (isRead || isLike || isSave)) {
                val w = if (isSave) 2.0 else if (isLike) 1.5 else 1.0
                sourceTotals[feedId] = (sourceTotals[feedId] ?: 0.0) + w
                val group = normalizeCategoryGroup(category)
                val catMap = sourceCatCounts.getOrPut(feedId) { HashMap() }
                catMap[group] = (catMap[group] ?: 0.0) + w
            }

            // Topic breakdown using clean entity/phrase extraction instead of raw split tokens
            val rawText = article?.title ?: event.payload.orEmpty()
            if (rawText.isNotBlank() && (isRead || isLike || isSave)) {
                val topics = extractDisplayTopics(rawText)
                for (topic in topics) {
                    if (isRead) {
                        topicReads[topic] = (topicReads[topic] ?: 0.0) + 1.0
                    } else {
                        topicEngagement[topic] = (topicEngagement[topic] ?: 0.0) + if (isSave) 2.0 else 1.5
                    }
                }
            }
        }

        // Include explicit whitelist topics as engagement
        for (kw in whitelist) {
            val clean = kw.trim()
            if (clean.isNotEmpty()) {
                topicEngagement[clean] = (topicEngagement[clean] ?: 0.0) + 3.0
            }
        }

        // 1. Category radar (top 6 categories)
        val allCats = (categoryInterest.keys + categoryReads.keys).distinct()
        val topCats = allCats
            .sortedByDescending { (categoryInterest[it] ?: 0.0) + (categoryReads[it] ?: 0.0) }
            .take(6)
        val maxCatVal = max(
            1.0,
            topCats.maxOfOrNull { max(categoryInterest[it] ?: 0.0, categoryReads[it] ?: 0.0) } ?: 1.0
        )
        val radar = topCats.map { cat ->
            CategoryRadarSlice(
                category = cat.replaceFirstChar { it.titlecase(Locale.getDefault()) },
                interestNorm = ((categoryInterest[cat] ?: 0.0) / maxCatVal).toFloat().coerceIn(0f, 1f),
                readNorm = ((categoryReads[cat] ?: 0.0) / maxCatVal).toFloat().coerceIn(0f, 1f)
            )
        }

        // 2. Sources x Category stacked bars (top 5)
        val totalSourceWeight = max(1.0, sourceTotals.values.sum())
        val sourcesByCategory = sourceTotals.entries
            .sortedByDescending { it.value }
            .take(5)
            .mapNotNull { (feedId, weight) ->
                val feed = feedsById[feedId] ?: return@mapNotNull null
                val catMap = sourceCatCounts[feedId].orEmpty()
                val catSum = max(1.0, catMap.values.sum())
                val order = listOf(GROUP_SCIENCE, GROUP_TECH, GROUP_ECONOMY, GROUP_POLITICS, GROUP_OTHER)
                val segments = order.mapNotNull { grp ->
                    val v = catMap[grp] ?: 0.0
                    if (v <= 0.0) null else CategorySegment(grp, (v / catSum).toFloat())
                }
                SourceCategoryBreakdown(
                    feedId = feedId,
                    title = feed.title,
                    totalWeight = weight,
                    shareFraction = (weight / totalSourceWeight).toFloat().coerceIn(0f, 1f),
                    segments = segments
                )
            }

        // 3. Interested vs Muted topics
        val mutedSet = linkedSetOf<String>()
        blacklist.map { it.trim() }.filter { it.isNotEmpty() }.forEach { mutedSet.add(it) }
        explicitRules
            .filter { it.targetType.equals("KEYWORD", ignoreCase = true) && it.sentiment < 0 }
            .map { it.targetValue.trim() }
            .filter { it.isNotEmpty() }
            .forEach { mutedSet.add(it) }
        val mutedLower = mutedSet.map { it.lowercase(Locale.ROOT) }.toSet()

        val allTopics = (topicReads.keys + topicEngagement.keys)
            .filter { it.length >= 3 && it.lowercase(Locale.ROOT) !in mutedLower }
            .distinct()
        val interestedTopics = allTopics
            .map { t ->
                val r = topicReads[t] ?: 0.0
                val e = topicEngagement[t] ?: 0.0
                val sum = r + e
                TopicSignalBreakdown(
                    topic = t.replaceFirstChar { it.titlecase(Locale.getDefault()) },
                    score = sum,
                    readFraction = if (sum > 0.0) (r / sum).toFloat() else 0f,
                    engagementFraction = if (sum > 0.0) (e / sum).toFloat() else 0f
                )
            }
            .sortedByDescending { it.score }
            .take(8)

        // 4. Countries x Signal Type
        val allCountries = (countryReads.keys + countryLikes.keys + countrySaves.keys + countryDislikes.keys).distinct()
        val countriesBySignal = allCountries
            .map { c ->
                val r = countryReads[c] ?: 0
                val l = countryLikes[c] ?: 0
                val s = countrySaves[c] ?: 0
                val d = countryDislikes[c] ?: 0
                CountrySignalBreakdown(
                    country = c,
                    total = r + l + s + d,
                    readCount = r,
                    likeCount = l,
                    saveCount = s,
                    dislikeCount = d
                )
            }
            .filter { it.total > 0 }
            .sortedByDescending { it.total }
            .take(5)

        return InterestProfileSnapshot(
            totalSignals = events.size,
            categoryRadar = radar,
            sourcesByCategory = sourcesByCategory,
            interestedTopics = interestedTopics,
            mutedTopics = mutedSet.toList(),
            countriesBySignal = countriesBySignal
        )
    }
}
