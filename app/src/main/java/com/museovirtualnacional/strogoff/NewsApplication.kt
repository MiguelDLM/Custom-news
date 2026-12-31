package com.museovirtualnacional.strogoff

import android.app.Application
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.museovirtualnacional.strogoff.data.local.AppDatabase
import com.museovirtualnacional.strogoff.data.repository.AdBlocker
import com.museovirtualnacional.strogoff.data.repository.NewsRepository
import com.museovirtualnacional.strogoff.data.repository.ScriptRepository
import com.museovirtualnacional.strogoff.data.repository.SettingsRepository
import com.museovirtualnacional.strogoff.util.NetworkUtils
import com.museovirtualnacional.strogoff.util.RssParser
import com.museovirtualnacional.strogoff.worker.NewsNotificationScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class NewsApplication : Application(), ImageLoaderFactory {
    lateinit var database: AppDatabase
    lateinit var newsRepository: NewsRepository
    lateinit var scriptRepository: ScriptRepository
    lateinit var settingsRepository: SettingsRepository

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(100L * 1024L * 1024L) // 100 MB disk cache for offline/Wi-Fi caching
                    .build()
            }
            .respectCacheHeaders(false) // Keep news thumbnails cached even if origin omits Cache-Control
            .crossfade(true)
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Empty migration: List<Category> to List<String> both compile to TEXT via TypeConverters
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE articles ADD COLUMN isRead INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `interaction_events` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `articleId` INTEGER,
                        `feedId` INTEGER,
                        `articleLink` TEXT,
                        `eventType` TEXT NOT NULL,
                        `dwellTimeMs` INTEGER NOT NULL,
                        `payload` TEXT,
                        `timestamp` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_interaction_events_articleId` ON `interaction_events` (`articleId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_interaction_events_feedId` ON `interaction_events` (`feedId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_interaction_events_timestamp` ON `interaction_events` (`timestamp`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `explicit_rules` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `targetType` TEXT NOT NULL,
                        `targetValue` TEXT NOT NULL,
                        `sentiment` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_explicit_rules_targetType_targetValue` ON `explicit_rules` (`targetType`, `targetValue`)")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE articles ADD COLUMN cachedHtml TEXT")
            }
        }

        database = Room.databaseBuilder(
            applicationContext,
            AppDatabase::class.java, "news-database"
        )
        .addMigrations(MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
        .fallbackToDestructiveMigration()
        .build()

        val rssParser = RssParser()
        settingsRepository = SettingsRepository(applicationContext)
        newsRepository = NewsRepository(
            database.feedDao(), 
            database.articleDao(), 
            rssParser,
            settingsRepository,
            applicationContext,
            database.searchHistoryDao(),
            database.interactionEventDao(),
            database.explicitRuleDao()
        )
        scriptRepository = ScriptRepository(database.scriptDao())

        // Preload AdBlocker with user's configured filter lists on app startup
        // On Wi-Fi: load disk cache + refresh lists from network; on mobile data: load disk cache only
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val enabledLists = settingsRepository.adBlockEnabledLists.first()
                val customLists = settingsRepository.adBlockCustomLists.first()
                if (NetworkUtils.isUnmeteredWifi(applicationContext)) {
                    AdBlocker.init(applicationContext, enabledLists, customLists)
                } else {
                    AdBlocker.initFromCacheOnly(applicationContext)
                }
            } catch (_: Exception) {
                // Keep built-in COMMON_ADS fallback active
            }
            try {
                NewsNotificationScheduler.reschedule(applicationContext, settingsRepository)
            } catch (_: Exception) {
                // WorkManager scheduling failure should not crash startup
            }
        }
    }
}
