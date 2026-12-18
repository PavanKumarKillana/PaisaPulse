package com.roastspend.app.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.roastspend.app.RoastSpendApp
import com.roastspend.app.domain.parser.NotificationParser
import com.roastspend.app.domain.parser.PackageWhitelist
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class UpiNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val packageName = sbn.packageName ?: return
        if (!PackageWhitelist.isAllowed(packageName)) return

        val notification = sbn.notification ?: return
        if (shouldIgnoreFlags(notification.flags)) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()

        if (title.isNullOrBlank() && text.isNullOrBlank() && bigText.isNullOrBlank()) return

        val parsed = NotificationParser.parse(
            packageName = packageName,
            title = title,
            text = text,
            bigText = bigText,
            postTimeMs = sbn.postTime
        ) ?: return

        val app = applicationContext as? RoastSpendApp ?: return
        serviceScope.launch {
            runCatching {
                app.container.spendRepository.ingestNotification(parsed)
            }.onFailure { err ->
                Log.w(TAG, "Failed to ingest parsed notification", err)
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "UpiNotifListener"

        fun shouldIgnoreFlags(flags: Int): Boolean {
            val isOngoing = (flags and Notification.FLAG_ONGOING_EVENT) != 0
            val isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0
            return isOngoing || isGroupSummary
        }
    }
}
