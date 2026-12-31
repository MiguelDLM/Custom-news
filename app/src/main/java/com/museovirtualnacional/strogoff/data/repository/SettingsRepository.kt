package com.museovirtualnacional.strogoff.data.repository

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    
    companion object {
        val THEME_KEY = stringPreferencesKey("theme") // light, dark, system
        val LANGUAGE_KEY = stringPreferencesKey("language") // en, es, etc.
        val REFRESH_INTERVAL_KEY = stringPreferencesKey("refresh_interval") 
        val KEYWORD_WHITELIST_KEY = stringSetPreferencesKey("keyword_whitelist")
        val KEYWORD_BLACKLIST_KEY = stringSetPreferencesKey("keyword_blacklist")
        val LAST_SYNC_KEY = longPreferencesKey("last_sync")
        // Hidden tabs feature removed - users can hide topics via kiosk/subscriptions now
        val TAB_ORDER_KEY = stringPreferencesKey("tab_order")
        val HIDDEN_CATEGORIES_KEY = stringSetPreferencesKey("hidden_categories")
        
        // AdBlocker
        val ADBLOCK_ENABLED_LISTS_KEY = stringSetPreferencesKey("adblock_enabled_lists")
        val ADBLOCK_CUSTOM_LISTS_KEY = stringSetPreferencesKey("adblock_custom_lists")
        val BROKEN_FEEDS_KEY = stringSetPreferencesKey("broken_feeds")
        val TEXT_SIZE_KEY = stringPreferencesKey("text_size") // small, medium, large, extra_large
        val FEEDSPOT_TOKEN_KEY = stringPreferencesKey("feedspot_token")
        val FEED_FOCUS_MODE_KEY = stringPreferencesKey("feed_focus_mode") // focus, balanced, all

        // Notifications & Data Saver
        val NOTIF_MORNING_ENABLED_KEY = booleanPreferencesKey("notif_morning_enabled")
        val NOTIF_MORNING_HOUR_KEY = intPreferencesKey("notif_morning_hour")
        val NOTIF_VIRAL_ENABLED_KEY = booleanPreferencesKey("notif_viral_enabled")
        val NOTIF_TOPICS_ENABLED_KEY = booleanPreferencesKey("notif_topics_enabled")
        val NOTIF_WIFI_ONLY_KEY = booleanPreferencesKey("notif_wifi_only")
        val NOTIF_LAST_MORNING_DATE_KEY = stringPreferencesKey("notif_last_morning_date")
        val NOTIF_LAST_ALERT_AT_KEY = longPreferencesKey("notif_last_alert_at")
        val NOTIF_SENT_KEYS_KEY = stringSetPreferencesKey("notif_sent_keys")
        val READER_FONT_KEY = stringPreferencesKey("reader_font")
        val UNREAD_ONLY_KEY = booleanPreferencesKey("unread_only")
    }

    val textSize: Flow<Float> = context.dataStore.data.map { preferences ->
        val str = preferences[TEXT_SIZE_KEY] ?: "1.0"
        str.toFloatOrNull() ?: 1.0f
    }

    val brokenFeeds: Flow<Set<String>> = context.dataStore.data.map { preferences ->
        preferences[BROKEN_FEEDS_KEY] ?: emptySet()
    }

    val lastSync: Flow<Long> = context.dataStore.data.map { preferences ->
        preferences[LAST_SYNC_KEY] ?: 0L
    }
    
    // previous hiddenTabs removed

    val tabOrder: Flow<List<String>> = context.dataStore.data.map { preferences ->
        val json = preferences[TAB_ORDER_KEY]
        if (json != null) {
            val list = mutableListOf<String>()
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                list.add(arr.getString(i))
            }
            list
        } else {
            emptyList()
        }
    }

    val hiddenCategories: Flow<Set<String>> = context.dataStore.data.map { preferences ->
        preferences[HIDDEN_CATEGORIES_KEY] ?: emptySet()
    }

    val theme: Flow<String> = context.dataStore.data.map { preferences ->
        preferences[THEME_KEY] ?: "system"
    }

    val language: Flow<String> = context.dataStore.data.map { preferences ->
        preferences[LANGUAGE_KEY] ?: "en"
    }

    val refreshInterval: Flow<String> = context.dataStore.data.map { preferences ->
        preferences[REFRESH_INTERVAL_KEY] ?: "30_min" // Default 30 min
    }

    val keywordWhitelist: Flow<Set<String>> = context.dataStore.data.map { preferences ->
        preferences[KEYWORD_WHITELIST_KEY] ?: emptySet()
    }

    val keywordBlacklist: Flow<Set<String>> = context.dataStore.data.map { preferences ->
        preferences[KEYWORD_BLACKLIST_KEY] ?: emptySet()
    }
    
    // AdBlocker
    val adBlockEnabledLists: Flow<Set<String>> = context.dataStore.data.map { preferences ->
        // Default: StevenBlack and OISD
        preferences[ADBLOCK_ENABLED_LISTS_KEY] ?: setOf(
            "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts",
            "https://oisd.nl/domainswild"
        )
    }

    val adBlockCustomLists: Flow<Set<String>> = context.dataStore.data.map { preferences ->
        preferences[ADBLOCK_CUSTOM_LISTS_KEY] ?: emptySet()
    }

    val feedspotToken: Flow<String> = context.dataStore.data.map { preferences ->
        preferences[FEEDSPOT_TOKEN_KEY] ?: ""
    }

    val feedFocusMode: Flow<String> = context.dataStore.data.map { preferences ->
        preferences[FEED_FOCUS_MODE_KEY] ?: "balanced"
    }

    val notifMorningEnabled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[NOTIF_MORNING_ENABLED_KEY] ?: true
    }

    val notifMorningHour: Flow<Int> = context.dataStore.data.map { preferences ->
        (preferences[NOTIF_MORNING_HOUR_KEY] ?: 8).coerceIn(6, 12)
    }

    val notifViralEnabled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[NOTIF_VIRAL_ENABLED_KEY] ?: true
    }

    val notifTopicsEnabled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[NOTIF_TOPICS_ENABLED_KEY] ?: true
    }

    val notifWifiOnly: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[NOTIF_WIFI_ONLY_KEY] ?: true
    }

    val notifLastMorningDate: Flow<String> = context.dataStore.data.map { preferences ->
        preferences[NOTIF_LAST_MORNING_DATE_KEY] ?: ""
    }

    val notifLastAlertAt: Flow<Long> = context.dataStore.data.map { preferences ->
        preferences[NOTIF_LAST_ALERT_AT_KEY] ?: 0L
    }

    val notifSentKeys: Flow<Set<String>> = context.dataStore.data.map { preferences ->
        preferences[NOTIF_SENT_KEYS_KEY] ?: emptySet()
    }

    val readerFont: Flow<String> = context.dataStore.data.map { preferences ->
        preferences[READER_FONT_KEY] ?: "serif"
    }

    val unreadOnly: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[UNREAD_ONLY_KEY] ?: false
    }

    suspend fun setTheme(theme: String) {
        context.dataStore.edit { preferences ->
            preferences[THEME_KEY] = theme
        }
    }

    suspend fun setLanguage(language: String) {
        context.dataStore.edit { preferences ->
            preferences[LANGUAGE_KEY] = language
        }
    }

    suspend fun setRefreshInterval(interval: String) {
        context.dataStore.edit { preferences ->
            preferences[REFRESH_INTERVAL_KEY] = interval
        }
    }

    suspend fun setKeywordWhitelist(whitelist: Set<String>) {
        context.dataStore.edit { preferences ->
            preferences[KEYWORD_WHITELIST_KEY] = whitelist
        }
    }

    suspend fun setKeywordBlacklist(blacklist: Set<String>) {
        context.dataStore.edit { preferences ->
            preferences[KEYWORD_BLACKLIST_KEY] = blacklist
        }
    }

    suspend fun setLastSync(time: Long) {
        context.dataStore.edit { preferences ->
            preferences[LAST_SYNC_KEY] = time
        }
    }
    
    // setHiddenTabs removed
    
    suspend fun setTabOrder(order: List<String>) {
        context.dataStore.edit { preferences ->
            preferences[TAB_ORDER_KEY] = JSONArray(order).toString()
        }
    }

    suspend fun setHiddenCategories(categories: Set<String>) {
        context.dataStore.edit { preferences ->
            preferences[HIDDEN_CATEGORIES_KEY] = categories
        }
    }
    
    suspend fun setAdBlockEnabledLists(lists: Set<String>) {
        context.dataStore.edit { preferences ->
            preferences[ADBLOCK_ENABLED_LISTS_KEY] = lists
        }
    }

    suspend fun setAdBlockCustomLists(lists: Set<String>) {
        context.dataStore.edit { preferences ->
            preferences[ADBLOCK_CUSTOM_LISTS_KEY] = lists
        }
    }

    suspend fun addBrokenFeed(url: String) {
        context.dataStore.edit { preferences ->
            val current = preferences[BROKEN_FEEDS_KEY] ?: emptySet()
            preferences[BROKEN_FEEDS_KEY] = current + url
        }
    }

    suspend fun setTextSize(size: Float) {
        context.dataStore.edit { preferences ->
            preferences[TEXT_SIZE_KEY] = size.toString()
        }
    }

    suspend fun setFeedspotToken(token: String) {
        context.dataStore.edit { preferences ->
            preferences[FEEDSPOT_TOKEN_KEY] = token
        }
    }

    suspend fun setFeedFocusMode(mode: String) {
        context.dataStore.edit { preferences ->
            preferences[FEED_FOCUS_MODE_KEY] = mode
        }
    }

    suspend fun setNotifMorningEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[NOTIF_MORNING_ENABLED_KEY] = enabled
        }
    }

    suspend fun setNotifMorningHour(hour: Int) {
        context.dataStore.edit { preferences ->
            preferences[NOTIF_MORNING_HOUR_KEY] = hour.coerceIn(6, 12)
        }
    }

    suspend fun setNotifViralEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[NOTIF_VIRAL_ENABLED_KEY] = enabled
        }
    }

    suspend fun setNotifTopicsEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[NOTIF_TOPICS_ENABLED_KEY] = enabled
        }
    }

    suspend fun setNotifWifiOnly(wifiOnly: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[NOTIF_WIFI_ONLY_KEY] = wifiOnly
        }
    }

    suspend fun setNotifLastMorningDate(date: String) {
        context.dataStore.edit { preferences ->
            preferences[NOTIF_LAST_MORNING_DATE_KEY] = date
        }
    }

    suspend fun setNotifLastAlertAt(timestampMs: Long) {
        context.dataStore.edit { preferences ->
            preferences[NOTIF_LAST_ALERT_AT_KEY] = timestampMs
        }
    }

    suspend fun recordNotifSentKey(key: String) {
        context.dataStore.edit { preferences ->
            val current = (preferences[NOTIF_SENT_KEYS_KEY] ?: emptySet()).toMutableList()
            if (!current.contains(key)) {
                current.add(key)
            }
            // Keep bounded so DataStore stays compact.
            val trimmed = if (current.size > 120) current.takeLast(120) else current
            preferences[NOTIF_SENT_KEYS_KEY] = trimmed.toSet()
        }
    }

    suspend fun setReaderFont(font: String) {
        context.dataStore.edit { preferences ->
            preferences[READER_FONT_KEY] = font
        }
    }

    suspend fun setUnreadOnly(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[UNREAD_ONLY_KEY] = enabled
        }
    }
}
