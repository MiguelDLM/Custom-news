package com.museovirtualnacional.strogoff.data.repository

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SuggestedFeedsAssetTest {
    @Test
    fun `suggested_feeds json is valid and all entries have url title and categories`() {
        val candidates = listOf(
            File("src/main/assets/suggested_feeds.json"),
            File("app/src/main/assets/suggested_feeds.json")
        )
        val file = candidates.firstOrNull { it.exists() }
        assertTrue("suggested_feeds.json not found", file != null && file.exists())

        val json = file!!.readText()
        val type = object : TypeToken<List<Map<String, Any>>>() {}.type
        val items: List<Map<String, Any>> = Gson().fromJson(json, type)

        assertFalse("suggested_feeds.json must not be empty", items.isEmpty())
        items.forEachIndexed { idx, entry ->
            val url = entry["url"] as? String
            val title = entry["title"] as? String
            val categories = entry["categories"] as? List<*>
            assertTrue("Entry $idx missing url", !url.isNullOrBlank())
            assertTrue("Entry $idx missing title", !title.isNullOrBlank())
            assertTrue("Entry $idx missing categories list", categories != null && categories.isNotEmpty())
        }
    }
}
