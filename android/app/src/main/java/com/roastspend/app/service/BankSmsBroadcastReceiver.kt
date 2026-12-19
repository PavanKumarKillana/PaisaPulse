package com.roastspend.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.roastspend.app.RoastSpendApp
import com.roastspend.app.domain.dedup.DedupResult
import com.roastspend.app.domain.parser.NotificationParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Listens for incoming bank transaction SMS via standard Android SMS_RECEIVED broadcasts,
 * completely independent of which default SMS/Messages app the device uses.
 * Never logs or uploads raw SMS bodies, OTPs, account numbers, or phone numbers.
 */
class BankSmsBroadcastReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) return

        val sender = messages.firstOrNull()?.originatingAddress
        val body = messages.joinToString("") { it.messageBody.orEmpty() }.trim()
        val timestampMs = messages.firstOrNull()?.timestampMillis?.takeIf { it > 0L }
            ?: System.currentTimeMillis()

        if (body.isBlank()) {
            DetectionDiagnostics.reportBankSms(
                eventReceived = true,
                detailsAvailable = false,
                transactionRecognized = false,
                status = DiagnosticStatus.DETAILS_UNAVAILABLE,
                timestampMs = timestampMs
            )
            return
        }

        val parsedDebit = NotificationParser.parseSmsDebit(sender, body, timestampMs)
        val parsedCredit = if (parsedDebit == null) {
            NotificationParser.parseSmsCredit(sender, body, timestampMs)
        } else {
            null
        }

        if (parsedDebit == null && parsedCredit == null) {
            DetectionDiagnostics.reportBankSms(
                eventReceived = true,
                detailsAvailable = true,
                transactionRecognized = false,
                status = DiagnosticStatus.UNSUPPORTED_FORMAT,
                timestampMs = timestampMs
            )
            return
        }

        val app = context.applicationContext as? RoastSpendApp ?: return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (parsedDebit != null) {
                    val res = app.container.spendRepository.ingestNotification(parsedDebit)
                    val savedOrDedup = res is DedupResult.Inserted || res is DedupResult.Merged
                    DetectionDiagnostics.reportBankSms(
                        eventReceived = true,
                        detailsAvailable = true,
                        transactionRecognized = savedOrDedup,
                        status = if (savedOrDedup) DiagnosticStatus.TRANSACTION_SAVED else DiagnosticStatus.WORKING,
                        timestampMs = timestampMs
                    )
                } else if (parsedCredit != null) {
                    app.container.spendRepository.onMoneyCredited(parsedCredit.amountPaise)
                    DetectionDiagnostics.reportBankSms(
                        eventReceived = true,
                        detailsAvailable = true,
                        transactionRecognized = true,
                        status = DiagnosticStatus.TRANSACTION_SAVED,
                        timestampMs = timestampMs
                    )
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
