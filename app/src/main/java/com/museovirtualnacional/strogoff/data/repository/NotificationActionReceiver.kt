package com.museovirtualnacional.strogoff.data.repository

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.museovirtualnacional.strogoff.NewsApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class NotificationActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_SHOW_MORE = "com.museovirtualnacional.strogoff.ACTION_SHOW_MORE"
        const val ACTION_SHOW_LESS = "com.museovirtualnacional.strogoff.ACTION_SHOW_LESS"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
        const val EXTRA_ARTICLE_URL = "extra_article_url"
        const val EXTRA_TOPIC = "extra_topic"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != ACTION_SHOW_MORE && action != ACTION_SHOW_LESS) return

        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
        val articleUrl = intent.getStringExtra(EXTRA_ARTICLE_URL).orEmpty()
        val explicitTopic = intent.getStringExtra(EXTRA_TOPIC)?.trim().orEmpty()

        if (notificationId != -1) {
            NotificationManagerCompat.from(context).cancel(notificationId)
        }

        val app = context.applicationContext as? NewsApplication ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val article = if (articleUrl.isNotBlank()) {
                    app.newsRepository.getArticleByLink(articleUrl)
                } else {
                    null
                }
                val topicKey = explicitTopic.ifBlank {
                    article?.category?.takeIf { it.isNotBlank() && !it.equals("General", ignoreCase = true) }.orEmpty()
                }

                when (action) {
                    ACTION_SHOW_MORE -> {
                        if (topicKey.isNotBlank()) {
                            app.newsRepository.boostTopic(topicKey)
                            val currentWhitelist = app.settingsRepository.keywordWhitelist.first()
                            if (currentWhitelist.none { it.equals(topicKey, ignoreCase = true) }) {
                                app.settingsRepository.setKeywordWhitelist(currentWhitelist + topicKey)
                            }
                        }
                        if (article != null) {
                            app.newsRepository.boostSource(article.feedId)
                        }
                    }

                    ACTION_SHOW_LESS -> {
                        if (article != null) {
                            app.newsRepository.hideArticle(article.id)
                        }
                        if (topicKey.isNotBlank()) {
                            app.newsRepository.muteTopic(topicKey)
                            val currentWhitelist = app.settingsRepository.keywordWhitelist.first()
                            val updatedWhitelist = currentWhitelist.filterNot {
                                it.equals(topicKey, ignoreCase = true)
                            }.toSet()
                            if (updatedWhitelist.size != currentWhitelist.size) {
                                app.settingsRepository.setKeywordWhitelist(updatedWhitelist)
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // Best-effort background feedback
            } finally {
                pendingResult.finish()
            }
        }
    }
}
