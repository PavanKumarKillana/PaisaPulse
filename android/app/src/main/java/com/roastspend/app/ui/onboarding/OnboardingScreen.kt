package com.roastspend.app.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.roastspend.app.service.NotificationListenerHealth

@Composable
fun OnboardingScreen(
    listenerEnabled: Boolean,
    smsPermissionGranted: Boolean,
    onSmsPermissionResult: (Boolean) -> Unit,
    onOpenSetupTest: () -> Unit,
    onContinue: () -> Unit
) {
    val context = LocalContext.current
    var confirmed18Plus by remember { mutableStateOf(false) }
    var notifPermissionAsked by remember { mutableStateOf(Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) }
    var settingsFallbackMessage by remember { mutableStateOf<String?>(null) }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        notifPermissionAsked = true
    }

    val smsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onSmsPermissionResult(granted)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Welcome to PaisaPulse", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "Smart UPI & bank expense tracking with habit alerts and regional voice feedback.",
            style = MaterialTheme.typography.bodyMedium
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Privacy & Data Handling", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "• Payment alerts are parsed on your phone. Transaction details are stored locally.\n" +
                        "• If you configure cloud sync or link an account, transaction records and sync metadata are sent to the configured Supabase service. Records include amount, category, label, source, timing, and status fields.\n" +
                        "• The transaction sync payload does not include raw notification or SMS text or UTR.\n" +
                        "• UPI and bank SMS detection do not require cloud sync. Cloud backup and account features need a network connection.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        // Section 1: UPI Notification Tracking
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("1. UPI Notification Tracking", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Reads payment notifications from Android apps when they expose a recognizable amount and payment direction. Turn on Notification access, then use the detection test after a payment. Some apps or lock-screen privacy settings hide details; PaisaPulse will not guess hidden amounts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = {
                        val opened = NotificationListenerHealth.openSafely(
                            context,
                            NotificationListenerHealth.settingsIntent(),
                            NotificationListenerHealth.appDetailsSettingsIntent(context)
                        )
                        if (!opened) {
                            settingsFallbackMessage = "Open Android Settings > Apps > Special app access > Notification access."
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (listenerEnabled) "UPI Notification Access: Active ✓" else "Open Notification Access Settings")
                }
                settingsFallbackMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }

        // Section 2: Bank Transaction SMS Tracking
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("2. Bank Transaction SMS (Optional)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Listens for incoming bank transaction SMS through Android's SMS_RECEIVED broadcast, independently of which SMS app displays it. PaisaPulse processes new messages only and does not read SMS history. SMS permission may not be available in every app distribution; manual entry remains available if you skip it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = { smsLauncher.launch(Manifest.permission.RECEIVE_SMS) },
                    enabled = !smsPermissionGranted,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (smsPermissionGranted) "Bank SMS Permission: Granted ✓" else "Allow Incoming Bank SMS")
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            OutlinedButton(
                onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (notifPermissionAsked) "Alert Banner Permission Requested ✓" else "Allow Spending Alert Banners")
            }
        }

        OutlinedButton(
            onClick = onOpenSetupTest,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Test UPI & Bank SMS Detection")
        }

        Text(
            "If detection stops, check that Notification access and (if enabled) SMS permission are still allowed. Some Android versions offer a Battery or Background activity setting for apps; allow background activity for PaisaPulse if your phone restricts it. Setting names vary by device. Retest after changing a setting. Payment apps may hide notification details, in which case automatic capture is unavailable.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Checkbox(
                checked = confirmed18Plus,
                onCheckedChange = { confirmed18Plus = it }
            )
            Text(
                "I confirm that I am 18 years or older.",
                style = MaterialTheme.typography.bodyMedium
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Button(
            onClick = onContinue,
            enabled = confirmed18Plus,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Start Using PaisaPulse")
        }
    }
}
