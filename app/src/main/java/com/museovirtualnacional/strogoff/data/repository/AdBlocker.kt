package com.museovirtualnacional.strogoff.data.repository

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedReader
import java.io.File
import java.io.StringReader
import java.util.Locale
import java.util.concurrent.TimeUnit

object AdBlocker {
    @Volatile
    private var blockedDomains: Set<String> = emptySet()

    @Volatile
    private var isInitialized = false

    @Volatile
    private var cacheFile: File? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    // Predefined sources map (URL -> Name/Key)
    val PREDEFINED_LISTS = mapOf(
        "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts" to "StevenBlack",
        "https://oisd.nl/domainswild" to "OISD",
        "https://adaway.org/hosts.txt" to "AdAway",
        "https://easylist.to/easylist/easylist.txt" to "EasyList",
        "https://easylist.to/easylist/easyprivacy.txt" to "EasyPrivacy"
    )

    val COSMETIC_AD_HIDE_JS: String = """
        (function() {
            try {
                if (document.getElementById('strogoff-adblock-css')) return;
                var style = document.createElement('style');
                style.id = 'strogoff-adblock-css';
                style.textContent = [
                    'ins.adsbygoogle',
                    '[id^="google_ads_iframe"]',
                    '[id^="div-gpt-ad"]',
                    '[class*="adsbygoogle"]',
                    '[data-ad-slot]',
                    '[data-ad-client]',
                    '[data-google-query-id]',
                    '.OUTBRAIN',
                    '[id^="taboola-"]',
                    '.trc_rbox_container',
                    '.mgbox',
                    '.teads-inread',
                    'iframe[src*="doubleclick.net"]',
                    'iframe[src*="googlesyndication.com"]',
                    'iframe[src*="amazon-adsystem.com"]',
                    'iframe[src*="taboola.com"]',
                    'iframe[src*="outbrain.com"]'
                ].join(', ') + ' { display: none !important; visibility: hidden !important; height: 0 !important; min-height: 0 !important; margin: 0 !important; padding: 0 !important; }';
                (document.head || document.documentElement).appendChild(style);
            } catch (e) {}
        })();
    """.trimIndent()

    suspend fun initFromCacheOnly(context: Context) {
        if (cacheFile == null) {
            cacheFile = File(context.cacheDir, "adblock_domains_cache.txt")
        }
        withContext(Dispatchers.IO) {
            loadFromDiskCache()
        }
    }

    suspend fun init(context: Context, enabledLists: Set<String>, customLists: Set<String>) {
        if (cacheFile == null) {
            cacheFile = File(context.cacheDir, "adblock_domains_cache.txt")
        }
        if (isInitialized) return

        // Load cached domains immediately so blocking works before network finishes
        withContext(Dispatchers.IO) {
            loadFromDiskCache()
        }

        reload(enabledLists, customLists)
    }

    suspend fun init(enabledLists: Set<String>, customLists: Set<String>) {
        if (isInitialized) return
        if (enabledLists.isEmpty() && customLists.isEmpty()) return
        reload(enabledLists, customLists)
    }

    suspend fun reload(enabledLists: Set<String>, customLists: Set<String>) {
        withContext(Dispatchers.IO) {
            val newDomains = HashSet<String>(COMMON_ADS.size + 65536)
            newDomains.addAll(COMMON_ADS)

            val allLists = (enabledLists + customLists).filter { it.isNotBlank() }
            var fetchedAny = false
            allLists.forEach { url ->
                if (fetchAndParseList(url, newDomains)) {
                    fetchedAny = true
                }
            }

            // If network failed for all lists, keep disk-cached domains merged with COMMON_ADS
            if (!fetchedAny && blockedDomains.size > COMMON_ADS.size) {
                newDomains.addAll(blockedDomains)
            } else if (fetchedAny) {
                saveToDiskCache(newDomains)
            }

            blockedDomains = newDomains
            isInitialized = true
        }
    }

    private fun loadFromDiskCache() {
        val file = cacheFile ?: return
        if (!file.exists()) return
        try {
            val cached = HashSet<String>(COMMON_ADS)
            file.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    val d = line.trim()
                    if (d.isNotEmpty()) cached.add(d)
                }
            }
            if (cached.size > blockedDomains.size) {
                blockedDomains = cached
            }
        } catch (_: Exception) {
            // Ignore cache read error
        }
    }

    private fun saveToDiskCache(domains: Set<String>) {
        val file = cacheFile ?: return
        try {
            file.bufferedWriter().use { writer ->
                domains.forEach { domain ->
                    writer.write(domain)
                    writer.newLine()
                }
            }
        } catch (_: Exception) {
            // Ignore cache write error
        }
    }

    private fun fetchAndParseList(url: String, target: MutableSet<String>): Boolean {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Android; Mobile) Strogoff/1.0")
                .build()
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return false
                val body = response.body?.string() ?: return false
                var addedCount = 0
                BufferedReader(StringReader(body)).use { reader ->
                    var line = reader.readLine()
                    while (line != null) {
                        val domain = parseDomainFromLine(line)
                        if (domain != null) {
                            target.add(domain)
                            addedCount++
                        }
                        line = reader.readLine()
                    }
                }
                addedCount > 0
            }
        } catch (_: Exception) {
            false
        }
    }

    internal fun parseDomainFromLine(rawLine: String): String? {
        var line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("#") || line.startsWith("!") || line.startsWith("@@")) {
            return null
        }
        // Skip cosmetic/element-hiding rules
        if (line.contains("##") || line.contains("#@#") || line.contains("#?#")) {
            return null
        }

        // Strip inline comments
        val hashIdx = line.indexOf('#')
        if (hashIdx > 0) {
            line = line.substring(0, hashIdx).trim()
        }

        // 1. AdBlock Plus / EasyList domain rule: ||example.com^ or ||example.com^$third-party
        if (line.startsWith("||")) {
            val rest = line.substring(2)
            val caretIdx = rest.indexOf('^')
            if (caretIdx > 0) {
                val candidate = rest.substring(0, caretIdx)
                // Only pure domain rules (no path or wildcard inside)
                if (!candidate.contains("/") && !candidate.contains("*")) {
                    return normalizeDomain(candidate)
                }
            }
            return null
        }

        // 2. OISD domainswild format: *.example.com
        if (line.startsWith("*.")) {
            return normalizeDomain(line.substring(2))
        }

        // 3. HOSTS format: 0.0.0.0 example.com or 127.0.0.1 example.com
        val parts = line.split(WHITESPACE_REGEX)
        if (parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1")) {
            return normalizeDomain(parts[1])
        }

        // 4. Plain domain list
        if (parts.size == 1 && !line.contains("/") && !line.contains(":") && !line.contains("*")) {
            return normalizeDomain(line)
        }

        return null
    }

    private fun normalizeDomain(raw: String): String? {
        val d = raw.trim().lowercase(Locale.ROOT).trimEnd('.')
        if (d.length < 4 || !d.contains('.')) return null
        if (d == "localhost" || d == "0.0.0.0" || d == "127.0.0.1" || d.endsWith(".local")) return null
        return d
    }

    fun isBlocked(url: String, isMainFrame: Boolean = false): Boolean {
        if (isMainFrame) return false
        return try {
            val uri = java.net.URI(url)
            val host = uri.host?.lowercase(Locale.ROOT) ?: return false
            val domains = blockedDomains

            var current = host
            while (current.contains('.')) {
                if (domains.contains(current)) return true
                val nextDot = current.indexOf('.')
                if (nextDot == -1 || nextDot == current.lastIndexOf('.')) break
                current = current.substring(nextDot + 1)
            }

            // Secondary path-based check for common first-party ad/prebid loaders
            val lowerUrl = url.lowercase(Locale.ROOT)
            BLOCKED_URL_FRAGMENTS.any { lowerUrl.contains(it) }
        } catch (_: Exception) {
            false
        }
    }

    fun blockedDomainCount(): Int = blockedDomains.size

    private val WHITESPACE_REGEX = Regex("\\s+")

    private val BLOCKED_URL_FRAGMENTS = listOf(
        "/pagead/js/",
        "/pagead/ads",
        "/tag/js/gpt.js",
        "/gampad/ads",
        "prebid.min.js",
        "/ads/ad-unit",
        "amazon-adsystem.com/aax2",
        "fundingchoices",
        "ad-blocking-recovery",
        "error-protection"
    )

    private val COMMON_ADS = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "fundingchoicesmessages.google.com",
        "googletagservices.com",
        "googletagmanager.com",
        "google-analytics.com",
        "getadmiral.com",
        "admiral.io",
        "blockadblock.com",
        "amazon-adsystem.com",
        "adnxs.com",
        "adsrvr.org",
        "adroll.com",
        "adform.net",
        "adcolony.com",
        "adblade.com",
        "adthrive.com",
        "adlightning.com",
        "adsafeprotected.com",
        "analytics.twitter.com",
        "ads.twitter.com",
        "bidswitch.net",
        "casalemedia.com",
        "chartbeat.com",
        "chartbeat.net",
        "contextweb.com",
        "criteo.com",
        "criteo.net",
        "doubleverify.com",
        "ezoic.net",
        "flashtalking.com",
        "gumgum.com",
        "hotjar.com",
        "indexww.com",
        "kargo.com",
        "krxd.net",
        "lijit.com",
        "media.net",
        "mediavine.com",
        "mgid.com",
        "moatads.com",
        "mookie1.com",
        "nativo.com",
        "onesignal.com",
        "openx.net",
        "outbrain.com",
        "parsely.com",
        "popads.net",
        "propellerads.com",
        "pub.network",
        "pubmatic.com",
        "quantserve.com",
        "raptive.com",
        "revcontent.com",
        "rubiconproject.com",
        "scorecardresearch.com",
        "seedtag.com",
        "sharethrough.com",
        "smartadserver.com",
        "spotxchange.com",
        "taboola.com",
        "teads.tv",
        "triplelift.com",
        "turn.com",
        "yieldmo.com",
        "zedo.com",
        "zemanta.com",
        "33across.com"
    )

    init {
        blockedDomains = COMMON_ADS
    }
}
