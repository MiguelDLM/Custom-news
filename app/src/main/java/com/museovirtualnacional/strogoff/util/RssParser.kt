package com.museovirtualnacional.strogoff.util

import android.util.Xml
import com.museovirtualnacional.strogoff.domain.model.Article
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.regex.Pattern

class RssParser {

    suspend fun parse(urlString: String): List<Article> {
        var currentUrl = urlString
        var redirectCount = 0
        var connection: HttpURLConnection? = null
        var responseCode = 0

        try {
            while (redirectCount < 5) {
                val url = URL(currentUrl)
                connection = url.openConnection() as HttpURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                connection.requestMethod = "GET"
                connection.setRequestProperty("User-Agent", "NewsReader/1.0 (Mobile)")
                connection.instanceFollowRedirects = false // Disable auto-redirect to handle protocol changes manually
                connection.connect()

                responseCode = connection.responseCode
                if (responseCode == HttpURLConnection.HTTP_MOVED_PERM ||
                    responseCode == HttpURLConnection.HTTP_MOVED_TEMP ||
                    responseCode == HttpURLConnection.HTTP_SEE_OTHER ||
                    responseCode == 307 ||
                    responseCode == 308
                ) {
                    val newUrl = connection.getHeaderField("Location")
                    connection.disconnect()
                    connection = null
                    if (newUrl == null) break
                    currentUrl = try {
                        URL(URL(currentUrl), newUrl).toString()
                    } catch (_: Exception) {
                        newUrl
                    }
                    redirectCount++
                } else {
                    break
                }
            }

            if (connection == null || responseCode != HttpURLConnection.HTTP_OK) {
                throw IllegalStateException("Unexpected response code: $responseCode")
            }

            connection.inputStream.use { inputStream ->
                return parseFeed(inputStream, currentUrl)
            }
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun discoverFeedUrls(pageUrl: String): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        val cleanPath = pageUrl.substringBefore('?').substringBefore('#').lowercase()
        if (cleanPath.endsWith(".xml") || cleanPath.endsWith(".rss") || cleanPath.endsWith(".atom")) {
            return@withContext listOf(pageUrl to "")
        }

        val response = Jsoup.connect(pageUrl)
            .userAgent("NewsReader/1.0 (Mobile)")
            .timeout(10000)
            .ignoreContentType(true)
            .execute()

        val contentType = response.contentType()?.lowercase().orEmpty()
        if ((contentType.contains("xml") || contentType.contains("rss") || contentType.contains("atom")) &&
            !contentType.contains("html")
        ) {
            return@withContext listOf(pageUrl to "")
        }

        val doc = response.parse()
        val baseUrl = doc.location().ifBlank { pageUrl }
        val results = mutableListOf<Pair<String, String>>()

        for (link in doc.select("link[rel][href]")) {
            val relTokens = link.attr("rel").lowercase().split(Regex("\\s+"))
            val type = link.attr("type").lowercase().trim()
            if ("alternate" in relTokens && (type == "application/rss+xml" || type == "application/atom+xml")) {
                val rawHref = link.attr("href").trim()
                if (rawHref.isEmpty()) continue
                val absUrl = link.absUrl("href").ifBlank {
                    try {
                        URL(URL(baseUrl), rawHref).toString()
                    } catch (_: Exception) {
                        ""
                    }
                }
                if (absUrl.isNotBlank()) {
                    results.add(absUrl to link.attr("title").trim())
                }
            }
        }

        results.distinctBy { it.first }
    }

    private fun parseFeed(inputStream: InputStream, baseUrl: String): List<Article> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(inputStream, null)

        // Ensure this is an RSS/Atom XML by checking the first START_TAG
        var rootChecked = false
        var eventType = parser.eventType
        val articles = mutableListOf<Article>()
        var currentTitle: String? = null
        var currentLink: String? = null
        var currentDescription: String? = null
        var currentPubDate: String? = null
        var currentImageUrl: String? = null
        var isInsideItem = false
        // Treat both RSS (<item>) and Atom (<entry>) as items

        while (eventType != XmlPullParser.END_DOCUMENT) {
            val name = parser.name
            if (!rootChecked && eventType == XmlPullParser.START_TAG) {
                val root = name?.lowercase()
                if (root != "rss" && root != "feed" && root != "rdf") {
                    // It might be HTML if root is "html"
                    if (root == "html") {
                        throw IllegalArgumentException("URL returned HTML content, not a valid RSS/Atom feed.")
                    }
                    throw IllegalArgumentException("Not an RSS/Atom feed (root element: $root)")
                }
                rootChecked = true
            }
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    if (name.equals("item", ignoreCase = true) || name.equals("entry", ignoreCase = true)) {
                        isInsideItem = true
                        currentTitle = null
                        currentLink = null
                        currentDescription = null
                        currentPubDate = null
                        currentImageUrl = null
                    } else if (isInsideItem) {
                        when (name.lowercase()) {
                            "title" -> currentTitle = android.text.Html.fromHtml(readText(parser), android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()
                            // link in RSS is text content, in Atom it's often an element with href attribute
                            "link" -> {
                                val href = parser.getAttributeValue(null, "href")
                                if (href != null) {
                                    currentLink = href
                                } else {
                                    val text = readText(parser)
                                    if (text.isNotBlank()) currentLink = text
                                }
                            }
                            // Atom may use summary or content
                            "description", "summary", "content", "content:encoded" -> {
                                val text = readText(parser)
                                if (currentDescription == null || (name.equals("content:encoded", ignoreCase = true) && text.length > (currentDescription?.length ?: 0))) {
                                    currentDescription = text
                                }
                                if (currentImageUrl == null) {
                                    currentImageUrl = extractImageFromHtml(currentDescription, baseUrl)
                                }
                            }
                            // pubDate in RSS, updated in Atom
                            "pubdate", "updated", "dc:date" -> currentPubDate = readText(parser)
                            "media:content", "enclosure" -> {
                                // Try to get url attribute
                                val url = parser.getAttributeValue(null, "url")
                                val type = parser.getAttributeValue(null, "type")
                                if (currentImageUrl == null && url != null && (type?.startsWith("image") == true || isImageExtension(url))) {
                                    currentImageUrl = url
                                }
                            }
                            "media:thumbnail" -> {
                                val url = parser.getAttributeValue(null, "url")
                                if (currentImageUrl == null && url != null) {
                                    currentImageUrl = url
                                }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (name.equals("item", ignoreCase = true) || name.equals("entry", ignoreCase = true)) {
                        isInsideItem = false
                        val cleanedDesc = cleanHtml(currentDescription)
                        val resolvedTitle = currentTitle?.trim()?.takeIf { it.isNotEmpty() }
                            ?: cleanedDesc?.take(120)?.trim()?.takeIf { it.isNotEmpty() }
                        val resolvedLink = currentLink?.trim()?.takeIf { it.isNotEmpty() }
                        if (resolvedTitle != null && resolvedLink != null) {
                            articles.add(
                                Article(
                                    title = resolvedTitle,
                                    link = resolvedLink,
                                    description = cleanedDesc,
                                    pubDate = currentPubDate,
                                    imageUrl = currentImageUrl
                                )
                            )
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        return articles
    }

    private fun readText(parser: XmlPullParser): String {
        val sb = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> sb.append(parser.text ?: "")
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return sb.toString()
    }

    private fun extractImageFromHtml(html: String?, baseUrl: String): String? {
        if (html == null) return null
        val matcher = Pattern.compile("src=[\"']([^\"']+)[\"']").matcher(html)
        return if (matcher.find()) {
            val rawUrl = matcher.group(1)?.trim().orEmpty()
            if (rawUrl.isEmpty()) return null
            try {
                URL(URL(baseUrl), rawUrl).toString()
            } catch (_: Exception) {
                rawUrl
            }
        } else {
            null
        }
    }

    private fun isImageExtension(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return path.endsWith(".jpg") || path.endsWith(".png") || path.endsWith(".jpeg") || path.endsWith(".webp") || path.endsWith(".gif")
    }

    private fun cleanHtml(html: String?): String? {
        // Robust HTML stripping and entity decoding
        if (html == null) return null
        var text = html.replace(Regex("<script.*?</script>", RegexOption.DOT_MATCHES_ALL), "")
        text = text.replace(Regex("<style.*?</style>", RegexOption.DOT_MATCHES_ALL), "")
        text = text.replace(Regex("<.*?>"), "")
        return android.text.Html.fromHtml(text, android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()
    }
}
