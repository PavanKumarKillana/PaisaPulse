package com.roastspend.app.domain.roast

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

interface RoastBannerNotifier {
    fun showFallbackBanner(roast: RoastResult): Boolean
}

class AndroidRoastBannerNotifier(
    private val context: Context
) : RoastBannerNotifier {

    override fun showFallbackBanner(roast: RoastResult): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return false

        ensureChannel(manager)

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("RoastSpend")
            .setContentText(roast.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(roast.message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        manager.notify(NOTIFICATION_ID, notification)
        return true
    }

    private fun ensureChannel(manager: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Roast Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Shows roast alerts when voice playback is unavailable."
            }
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "roast_alerts"
        private const val NOTIFICATION_ID = 3001
    }
}
