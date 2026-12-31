package com.museovirtualnacional.strogoff.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.museovirtualnacional.strogoff.data.local.entity.ArticleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ArticleDao {
    @Query("SELECT * FROM articles WHERE isHidden = 0 AND TRIM(title) != '' ORDER BY pubDateMillis DESC")
    fun getAllArticles(): Flow<List<ArticleEntity>>

    @Query("SELECT * FROM articles WHERE isHidden = 0 AND TRIM(title) != '' ORDER BY pubDateMillis DESC LIMIT :limit")
    fun getRecentArticlesFlow(limit: Int): Flow<List<ArticleEntity>>

    @Query("SELECT * FROM articles WHERE category = :category COLLATE NOCASE AND isHidden = 0 AND TRIM(title) != '' ORDER BY pubDateMillis DESC")
    fun getArticlesByCategory(category: String): Flow<List<ArticleEntity>>

    @Query("DELETE FROM articles WHERE TRIM(title) = '' AND isSaved = 0")
    suspend fun deleteBlankTitleArticles()

    // Use COLLATE NOCASE to make searches case-insensitive and more reliable across locales
    @Query("SELECT * FROM articles WHERE (title LIKE '%' || :query || '%' COLLATE NOCASE OR description LIKE '%' || :query || '%' COLLATE NOCASE) AND isHidden = 0 ORDER BY pubDateMillis DESC")
    suspend fun searchArticles(query: String): List<ArticleEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE) // Ignore duplicates based on link unique index
    suspend fun insertArticles(articles: List<ArticleEntity>)

    @Query("DELETE FROM articles WHERE feedId = :feedId")
    suspend fun deleteArticlesByFeed(feedId: Int)
    
    @Query("DELETE FROM articles WHERE isSaved = 0")
    suspend fun clearAllUnsaved()

    @Query("UPDATE articles SET isHidden = 1 WHERE id = :articleId")
    suspend fun hideArticle(articleId: Long)

    @Query("SELECT * FROM articles WHERE isSaved = 1 AND isHidden = 0 ORDER BY pubDateMillis DESC")
    fun getSavedArticles(): Flow<List<ArticleEntity>>

    @Query("SELECT * FROM articles WHERE isHidden = 0 ORDER BY pubDateMillis DESC")
    suspend fun getAllArticlesOnce(): List<ArticleEntity>

    @Query("SELECT * FROM articles WHERE pubDateMillis >= :sinceMillis AND isHidden = 0 ORDER BY pubDateMillis DESC")
    suspend fun getRecentArticlesSince(sinceMillis: Long): List<ArticleEntity>

    @Query("SELECT * FROM articles WHERE link = :link LIMIT 1")
    suspend fun getArticleByLink(link: String): ArticleEntity?

    @Query("UPDATE articles SET isSaved = :saved WHERE id = :articleId")
    suspend fun setSaved(articleId: Long, saved: Boolean)

    @Query("UPDATE articles SET isRead = :read WHERE id = :articleId")
    suspend fun setRead(articleId: Long, read: Boolean)

    @Query("UPDATE articles SET isRead = 1 WHERE link = :link")
    suspend fun markReadByLink(link: String)

    @Query("DELETE FROM articles WHERE isSaved = 0 AND pubDateMillis > 0 AND pubDateMillis < :cutoffMillis")
    suspend fun pruneOldUnsaved(cutoffMillis: Long)

    @Query("UPDATE articles SET isRead = 1 WHERE isRead = 0")
    suspend fun markAllAsRead()

    @Query("UPDATE articles SET isRead = 1 WHERE category = :category COLLATE NOCASE AND isRead = 0")
    suspend fun markCategoryAsRead(category: String)

    @Query("UPDATE articles SET cachedHtml = :html WHERE link = :link")
    suspend fun updateCachedHtml(link: String, html: String)
}
