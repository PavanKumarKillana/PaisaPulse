package com.roastspend.app.domain.roast

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.roastspend.app.widget.QuickAddActivity

interface RoastBannerNotifier {
    fun showFallbackBanner(roast: RoastResult, silent: Boolean = false): Boolean
    fun showRedactedPaymentPrompt(appName: String): Boolean = false
}

class AndroidRoastBannerNotifier(
    private val context: Context
) : RoastBannerNotifier {

    override fun showFallbackBanner(roast: RoastResult, silent: Boolean): Boolean {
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

        val titleSuffix = when (roast.trigger) {
            RoastTrigger.CHILL_SAVE -> "Pocket Check"
            RoastTrigger.WATCH_OUT -> "Hold Up"
            RoastTrigger.DANGER -> "Low Budget Alert"
            RoastTrigger.OVERSPEND -> "Over Limit!"
            RoastTrigger.HABIT_REPEAT -> "Habit Busted"
        }

        // Channel has no system sound so heads-up banner pops down visually without talking over the voice note
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("PaisaPulse • $titleSuffix")
            .setContentText(roast.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(roast.message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .build()

        manager.notify(NOTIFICATION_ID, notification)
        return true
    }

    override fun showRedactedPaymentPrompt(appName: String): Boolean {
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

        val quickAddIntent = Intent(context, QuickAddActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            3002,
            quickAddIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_input_add)
            .setContentTitle("PaisaPulse • Log $appName Spend")
            .setContentText("Details were hidden by device privacy. Tap to log in 2 seconds.")
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        manager.notify(REDACTED_NOTIFICATION_ID, notification)
        return true
    }

    private fun ensureChannel(manager: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Spend & Voice Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Shows heads-up spend alerts alongside voice notes."
                setSound(null, null)
            }
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "roast_alerts_v2"
        private const val NOTIFICATION_ID = 3001
        private const val REDACTED_NOTIFICATION_ID = 3002
    }
}
