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
import androidx.compose.ui.unit.dp
import com.roastspend.app.service.NotificationListenerHealth

@Composable
fun OnboardingScreen(
    listenerEnabled: Boolean,
    onContinue: () -> Unit
) {
    val context = LocalContext.current
    var confirmed18Plus by remember { mutableStateOf(false) }
    var notifPermissionAsked by remember { mutableStateOf(Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        notifPermissionAsked = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Welcome to PaisaPulse", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Your smart UPI expense tracker with habit alerts & regional voice feedback.",
            style = MaterialTheme.typography.bodyMedium
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("How your data is handled", style = MaterialTheme.typography.titleMedium)
                Text(
                    "• PaisaPulse reads payment alerts locally from PhonePe, GPay, Paytm, BHIM, and Messages.\n" +
                        "• Only amount, category, masked merchant label, time bucket, and timestamp are saved.\n" +
                        "• Raw notification text, phone numbers, account numbers, and UTRs are NEVER uploaded.\n" +
                        "• The app works 100% offline without sign-in.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Optional Permissions", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(
                    onClick = { context.startActivity(NotificationListenerHealth.settingsIntent()) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (listenerEnabled) "UPI Notification Access: Active ✓" else "Enable UPI Notification Access")
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    OutlinedButton(
                        onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (notifPermissionAsked) "Roast Banner Permission Requested ✓" else "Allow Roast Banner Notifications")
                    }
                }
            }
        }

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

        Spacer(modifier = Modifier.height(8.dp))

        Button(
            onClick = onContinue,
            enabled = confirmed18Plus,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Start Using PaisaPulse")
        }
    }
}
