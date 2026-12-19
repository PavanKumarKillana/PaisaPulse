package com.roastspend.app.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.roastspend.app.service.ChannelDiagnostic
import com.roastspend.app.service.DetectionDiagnostics
import com.roastspend.app.service.DiagnosticStatus
import com.roastspend.app.service.NotificationListenerHealth

@Composable
fun SetupTestScreen(
    listenerEnabled: Boolean,
    smsPermissionGranted: Boolean,
    onRequestSmsPermission: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val diagnostics by DetectionDiagnostics.state.collectAsState()

    val upiOverallStatus = if (!listenerEnabled) {
        DiagnosticStatus.PERMISSION_REQUIRED
    } else if (!diagnostics.upi.eventReceived) {
        DiagnosticStatus.NO_EVENT_RECEIVED
    } else {
        diagnostics.upi.status
    }

    val smsOverallStatus = if (!smsPermissionGranted) {
        DiagnosticStatus.PERMISSION_REQUIRED
    } else if (!diagnostics.bankSms.eventReceived) {
        DiagnosticStatus.NO_EVENT_RECEIVED
    } else {
        diagnostics.bankSms.status
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Detection Setup Test",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            TextButton(onClick = onClose) {
                Text("Done")
            }
        }

        Text(
            text = "Send or receive a small UPI payment or bank alert to verify live detection below. No raw messages are uploaded.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        DiagnosticChannelCard(
            title = "UPI Notifications",
            permissionStepLabel = "1. Notification access enabled?",
            permissionGranted = listenerEnabled,
            eventStepLabel = "2. Payment notification received?",
            detailsStepLabel = "3. Transaction details available?",
            savedStepLabel = "4. Transaction recognised and saved?",
            diagnostic = diagnostics.upi,
            overallStatus = upiOverallStatus,
            actionLabel = if (!listenerEnabled) "Open Notification Access" else null,
            onAction = {
                NotificationListenerHealth.openSafely(
                    context,
                    NotificationListenerHealth.settingsIntent(),
                    NotificationListenerHealth.appDetailsSettingsIntent(context)
                )
            }
        )

        DiagnosticChannelCard(
            title = "Bank Transaction SMS",
            permissionStepLabel = "1. SMS access available and permission granted?",
            permissionGranted = smsPermissionGranted,
            eventStepLabel = "2. Bank SMS received?",
            detailsStepLabel = "3. Transaction details available?",
            savedStepLabel = "4. Transaction recognised and saved?",
            diagnostic = diagnostics.bankSms,
            overallStatus = smsOverallStatus,
            actionLabel = if (!smsPermissionGranted) "Grant SMS Permission" else null,
            onAction = onRequestSmsPermission
        )

        OutlinedButton(
            onClick = { DetectionDiagnostics.reset() },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Reset Live Test Status")
        }

        Button(
            onClick = onClose,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Back to App")
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun DiagnosticChannelCard(
    title: String,
    permissionStepLabel: String,
    permissionGranted: Boolean,
    eventStepLabel: String,
    detailsStepLabel: String,
    savedStepLabel: String,
    diagnostic: ChannelDiagnostic,
    overallStatus: DiagnosticStatus,
    actionLabel: String?,
    onAction: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Surface(
                    shape = RoundedCornerShape(50),
                    color = when (overallStatus) {
                        DiagnosticStatus.TRANSACTION_SAVED, DiagnosticStatus.WORKING ->
                            MaterialTheme.colorScheme.primaryContainer
                        DiagnosticStatus.PERMISSION_REQUIRED, DiagnosticStatus.DETAILS_UNAVAILABLE, DiagnosticStatus.UNSUPPORTED_FORMAT ->
                            MaterialTheme.colorScheme.errorContainer
                        DiagnosticStatus.NO_EVENT_RECEIVED ->
                            MaterialTheme.colorScheme.secondaryContainer
                    }
                ) {
                    Text(
                        text = overallStatus.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            StepRow(permissionStepLabel, if (permissionGranted) "Yes" else "No")
            StepRow(eventStepLabel, if (diagnostic.eventReceived) "Yes" else "Waiting")
            StepRow(
                detailsStepLabel,
                when {
                    !diagnostic.eventReceived -> "Waiting"
                    diagnostic.detailsAvailable -> "Yes"
                    else -> "Details unavailable"
                }
            )
            StepRow(
                savedStepLabel,
                when {
                    !diagnostic.eventReceived -> "Waiting"
                    diagnostic.transactionRecognized -> "Yes"
                    else -> overallStatus.label
                }
            )

            if (actionLabel != null) {
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedButton(onClick = onAction, modifier = Modifier.fillMaxWidth()) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
private fun StepRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
    }
}
