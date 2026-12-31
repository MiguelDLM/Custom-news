package com.museovirtualnacional.strogoff.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.museovirtualnacional.strogoff.MainActivity
import com.museovirtualnacional.strogoff.NewsApplication
import com.museovirtualnacional.strogoff.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class StrogoffWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as NewsApplication
                val articles = app.database.articleDao().getAllArticlesOnce().take(4)

                val itemIds = intArrayOf(
                    R.id.widget_item_1,
                    R.id.widget_item_2,
                    R.id.widget_item_3,
                    R.id.widget_item_4
                )

                val headerIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val headerPendingIntent = PendingIntent.getActivity(
                    context,
                    0,
                    headerIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )

                for (appWidgetId in appWidgetIds) {
                    val views = RemoteViews(context.packageName, R.layout.widget_strogoff)
                    views.setOnClickPendingIntent(R.id.widget_header, headerPendingIntent)

                    if (articles.isEmpty()) {
                        views.setViewVisibility(R.id.widget_empty, View.VISIBLE)
                        for (id in itemIds) {
                            views.setViewVisibility(id, View.GONE)
                        }
                    } else {
                        views.setViewVisibility(R.id.widget_empty, View.GONE)
                        for (i in itemIds.indices) {
                            if (i < articles.size) {
                                val article = articles[i]
                                views.setViewVisibility(itemIds[i], View.VISIBLE)
                                views.setTextViewText(itemIds[i], article.title)
                                val itemIntent = Intent(context, MainActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                    putExtra("article_url", article.link)
                                }
                                val itemPendingIntent = PendingIntent.getActivity(
                                    context,
                                    i + 1,
                                    itemIntent,
                                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                                )
                                views.setOnClickPendingIntent(itemIds[i], itemPendingIntent)
                            } else {
                                views.setViewVisibility(itemIds[i], View.GONE)
                            }
                        }
                    }

                    appWidgetManager.updateAppWidget(appWidgetId, views)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
