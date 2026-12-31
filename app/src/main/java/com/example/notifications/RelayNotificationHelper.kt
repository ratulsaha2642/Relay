package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.R

/**
 * Posts local notifications for offline messages, Quick Share transfers,
 * and Emergency Broadcasts without relying on cloud push services.
 */
class RelayNotificationHelper(
    context: Context,
    private val isEnabled: () -> Boolean,
) {
    private val appContext = context.applicationContext

    init {
        createChannels()
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channels = listOf(
            NotificationChannel(
                CHANNEL_MESSAGES,
                "Local Messages",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = "Notifications for nearby offline messages" },
            NotificationChannel(
                CHANNEL_QUICK_SHARE,
                "Quick Share",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = "Incoming clipboard & file transfer requests" },
            NotificationChannel(
                CHANNEL_EMERGENCY,
                "Emergency Broadcasts",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = "High-priority alerts from connected nearby devices" },
        )
        channels.forEach { mgr.createNotificationChannel(it) }
    }

    private fun canPost(): Boolean {
        if (!isEnabled()) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun postSafely(id: Int, notification: android.app.Notification) {
        try {
            NotificationManagerCompat.from(appContext).notify(id, notification)
        } catch (_: SecurityException) {
            // Permission may be revoked concurrently on Android 13+.
        }
    }

    fun showMessage(sender: String, body: String, conversationId: String) {
        if (!canPost()) return
        val notif = NotificationCompat.Builder(appContext, CHANNEL_MESSAGES)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(sender)
            .setContentText(body.take(160))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
        postSafely(conversationId.hashCode(), notif)
    }

    fun showQuickShare(sender: String, preview: String, shareId: String) {
        if (!canPost()) return
        val notif = NotificationCompat.Builder(appContext, CHANNEL_QUICK_SHARE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Quick Share from $sender")
            .setContentText(preview.take(140))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        postSafely(shareId.hashCode(), notif)
    }

    fun showEmergencyAlert(sender: String, message: String, alertId: String) {
        if (!canPost()) return
        val notif = NotificationCompat.Builder(appContext, CHANNEL_EMERGENCY)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("EMERGENCY: $sender")
            .setContentText(message.take(200))
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setAutoCancel(true)
            .build()
        postSafely(alertId.hashCode(), notif)
    }

    companion object {
        const val CHANNEL_MESSAGES = "relay_messages"
        const val CHANNEL_QUICK_SHARE = "relay_quick_share"
        const val CHANNEL_EMERGENCY = "relay_emergency"
    }
}
