package com.museovirtualnacional.strogoff.data.repository

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.museovirtualnacional.strogoff.MainActivity
import com.museovirtualnacional.strogoff.R

class NotificationHelper(private val context: Context) {

    companion object {
        const val CHANNEL_MORNING_DIGEST = "news_morning_digest"
        const val CHANNEL_VIRAL_BREAKING = "news_viral_breaking"
        const val CHANNEL_TOPICS = "news_topics"
        private const val MORNING_DIGEST_NOTIFICATION_ID = 1001
    }

    private fun ensureChannel(
        channelId: String,
        name: String,
        descriptionText: String,
        importance: Int
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, name, importance).apply {
                description = descriptionText
            }
            val notificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun contentPendingIntent(requestCode: Int, articleUrl: String?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (!articleUrl.isNullOrBlank()) {
                putExtra("article_url", articleUrl)
            }
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun actionPendingIntent(
        requestCode: Int,
        action: String,
        notificationId: Int,
        articleUrl: String,
        topic: String?
    ): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            this.action = action
            putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            putExtra(NotificationActionReceiver.EXTRA_ARTICLE_URL, articleUrl)
            if (!topic.isNullOrBlank()) {
                putExtra(NotificationActionReceiver.EXTRA_TOPIC, topic)
            }
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    @SuppressLint("MissingPermission")
    fun sendMorningDigest(
        headlines: List<Pair<String, String>>,
        largeIcon: Bitmap? = null
    ) {
        if (headlines.isEmpty() || !hasPermission()) return
        ensureChannel(
            channelId = CHANNEL_MORNING_DIGEST,
            name = "Resumen matutino",
            descriptionText = "Resumen diario con las noticias más destacadas de la mañana",
            importance = NotificationManager.IMPORTANCE_DEFAULT
        )

        val topUrl = headlines.firstOrNull()?.second
        val bullets = headlines.take(4).joinToString("\n") { (title, _) -> "• $title" }
        val bigStyle = NotificationCompat.BigTextStyle()
            .setBigContentTitle("Resumen de la mañana (${headlines.size})")
            .bigText(bullets)

        val builder = NotificationCompat.Builder(context, CHANNEL_MORNING_DIGEST)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("${context.getString(R.string.app_name)} · Resumen matutino")
            .setContentText(headlines.first().first)
            .setStyle(bigStyle)
            .setShowWhen(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(contentPendingIntent(MORNING_DIGEST_NOTIFICATION_ID, topUrl))
            .setAutoCancel(true)
        if (largeIcon != null) {
            builder.setLargeIcon(largeIcon)
        }

        notifySafely(MORNING_DIGEST_NOTIFICATION_ID, builder)
    }

    @SuppressLint("MissingPermission")
    fun sendViralNotification(
        title: String,
        sourceCount: Int,
        articleUrl: String,
        largeIcon: Bitmap? = null,
        topic: String? = null
    ) {
        if (!hasPermission()) return
        ensureChannel(
            channelId = CHANNEL_VIRAL_BREAKING,
            name = "Noticias virales e importantes",
            descriptionText = "Historias relevantes cubiertas por múltiples medios",
            importance = NotificationManager.IMPORTANCE_HIGH
        )

        val notificationId = ("viral_$articleUrl").hashCode()
        val header = "Tendencia · $sourceCount medios"
        val builder = NotificationCompat.Builder(context, CHANNEL_VIRAL_BREAKING)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(header)
            .setContentText(title)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(header)
                    .bigText(title)
            )
            .setShowWhen(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(contentPendingIntent(notificationId, articleUrl))
            .addAction(
                0,
                "Ver más",
                actionPendingIntent(
                    requestCode = notificationId xor 1,
                    action = NotificationActionReceiver.ACTION_SHOW_MORE,
                    notificationId = notificationId,
                    articleUrl = articleUrl,
                    topic = topic
                )
            )
            .addAction(
                0,
                "Ver menos",
                actionPendingIntent(
                    requestCode = notificationId xor 2,
                    action = NotificationActionReceiver.ACTION_SHOW_LESS,
                    notificationId = notificationId,
                    articleUrl = articleUrl,
                    topic = topic
                )
            )
            .setAutoCancel(true)
        if (largeIcon != null) {
            builder.setLargeIcon(largeIcon)
        }

        notifySafely(notificationId, builder)
    }

    @SuppressLint("MissingPermission")
    fun sendTopicNotification(
        topic: String,
        title: String,
        articleUrl: String,
        largeIcon: Bitmap? = null
    ) {
        if (!hasPermission()) return
        ensureChannel(
            channelId = CHANNEL_TOPICS,
            name = "Temas de interés",
            descriptionText = "Noticias nuevas sobre tus palabras clave y temas favoritos",
            importance = NotificationManager.IMPORTANCE_DEFAULT
        )

        val notificationId = ("topic_$articleUrl").hashCode()
        val header = "Tema: $topic"
        val builder = NotificationCompat.Builder(context, CHANNEL_TOPICS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(header)
            .setContentText(title)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(header)
                    .bigText(title)
            )
            .setShowWhen(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(contentPendingIntent(notificationId, articleUrl))
            .addAction(
                0,
                "Ver más",
                actionPendingIntent(
                    requestCode = notificationId xor 1,
                    action = NotificationActionReceiver.ACTION_SHOW_MORE,
                    notificationId = notificationId,
                    articleUrl = articleUrl,
                    topic = topic
                )
            )
            .addAction(
                0,
                "Ver menos",
                actionPendingIntent(
                    requestCode = notificationId xor 2,
                    action = NotificationActionReceiver.ACTION_SHOW_LESS,
                    notificationId = notificationId,
                    articleUrl = articleUrl,
                    topic = topic
                )
            )
            .setAutoCancel(true)
        if (largeIcon != null) {
            builder.setLargeIcon(largeIcon)
        }

        notifySafely(notificationId, builder)
    }

    fun sendNotification(title: String, articleUrl: String) {
        sendTopicNotification("Noticias", title, articleUrl)
    }

    @SuppressLint("MissingPermission")
    private fun notifySafely(notificationId: Int, builder: NotificationCompat.Builder) {
        try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        } catch (_: SecurityException) {
            // Permission not granted
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun hasPermission(): Boolean {
        // On Android < 13 (TIRAMISU) the POST_NOTIFICATIONS permission is not required
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }
}
