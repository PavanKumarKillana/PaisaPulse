package com.roastspend.app.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.roastspend.app.data.local.PresetChip
import com.roastspend.app.data.local.UserPrefs
import com.roastspend.app.service.NotificationListenerHealth
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    prefs: UserPrefs,
    listenerEnabled: Boolean,
    cloudConfigured: Boolean,
    onSaveBudgets: suspend (dailyPaise: Long, monthlyPaise: Long) -> Unit,
    onSaveVoice: suspend (enabled: Boolean, quietStart: Int, quietEnd: Int) -> Unit,
    onSavePresets: suspend (List<PresetChip>) -> Unit,
    onToggleConsent: suspend (Boolean) -> Unit,
    onSyncNow: suspend () -> String,
    onLinkGoogle: suspend () -> String,
    onDeleteAccount: suspend () -> String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var dailyRupees by remember(prefs.dailyLimitPaise) { mutableStateOf((prefs.dailyLimitPaise / 100L).toString()) }
    var monthlyRupees by remember(prefs.monthlyLimitPaise) { mutableStateOf((prefs.monthlyLimitPaise / 100L).toString()) }
    var voiceEnabled by remember(prefs.voiceEnabled) { mutableStateOf(prefs.voiceEnabled) }
    var quietStart by remember(prefs.quietStartHour) { mutableStateOf(prefs.quietStartHour.toString()) }
    var quietEnd by remember(prefs.quietEndHour) { mutableStateOf(prefs.quietEndHour.toString()) }
    val presets = remember(prefs.presetChipsJson) { prefs.parsedPresets() }
    var p0Label by remember(presets) { mutableStateOf(presets.getOrNull(0)?.label ?: "Tea") }
    var p0Amt by remember(presets) { mutableStateOf(((presets.getOrNull(0)?.amountPaise ?: 2000L) / 100L).toString()) }
    var savedBanner by remember { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val postNotifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Settings & Health", style = MaterialTheme.typography.headlineSmall)

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Listener Health Check", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (listenerEnabled) "UPI Notification Listener: Active ✓" else "UPI Notification Listener: Needs Attention",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    if (postNotifGranted) "Banner Notifications: Allowed ✓" else "Banner Notifications: Disabled (enable in App Settings)",
                    style = MaterialTheme.typography.bodySmall
                )
                if (!listenerEnabled) {
                    OutlinedButton(onClick = { context.startActivity(NotificationListenerHealth.settingsIntent()) }) {
                        Text("Fix Notification Access")
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Budget Limits", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = dailyRupees,
                    onValueChange = { dailyRupees = it.filter(Char::isDigit) },
                    label = { Text("Daily Limit (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = monthlyRupees,
                    onValueChange = { monthlyRupees = it.filter(Char::isDigit) },
                    label = { Text("Monthly Limit (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        val d = (dailyRupees.toLongOrNull() ?: 500L).coerceAtLeast(1L) * 100L
                        val m = (monthlyRupees.toLongOrNull() ?: 15000L).coerceAtLeast(1L) * 100L
                        scope.launch {
                            onSaveBudgets(d, m)
                            savedBanner = "Budgets saved"
                        }
                    }
                ) {
                    Text("Save Budgets")
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Voice & Quiet Hours", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Play Voice Roasts")
                    Switch(checked = voiceEnabled, onCheckedChange = { voiceEnabled = it })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = quietStart,
                        onValueChange = { quietStart = it.filter(Char::isDigit) },
                        label = { Text("Quiet Start (0-23)") },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = quietEnd,
                        onValueChange = { quietEnd = it.filter(Char::isDigit) },
                        label = { Text("Quiet End (0-23)") },
                        modifier = Modifier.weight(1f)
                    )
                }
                Button(
                    onClick = {
                        scope.launch {
                            onSaveVoice(
                                voiceEnabled,
                                quietStart.toIntOrNull() ?: 23,
                                quietEnd.toIntOrNull() ?: 7
                            )
                            savedBanner = "Voice settings saved"
                        }
                    }
                ) {
                    Text("Save Voice Settings")
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("First Widget Preset Chip", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = p0Label,
                        onValueChange = { p0Label = it },
                        label = { Text("Label") },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = p0Amt,
                        onValueChange = { p0Amt = it.filter(Char::isDigit) },
                        label = { Text("₹") },
                        modifier = Modifier.weight(1f)
                    )
                }
                Button(
                    onClick = {
                        val updated = presets.toMutableList()
                        if (updated.isNotEmpty()) {
                            updated[0] = updated[0].copy(
                                label = p0Label.trim().ifEmpty { "Tea" },
                                amountPaise = (p0Amt.toLongOrNull() ?: 20L).coerceAtLeast(1L) * 100L
                            )
                        }
                        scope.launch {
                            onSavePresets(updated)
                            savedBanner = "Widget preset updated"
                        }
                    }
                ) {
                    Text("Save Preset")
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Privacy & Research Consent", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Help improve spending insights")
                        Text(
                            "Optional (default OFF). App works fully if declined.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(
                        checked = prefs.insightsConsent,
                        onCheckedChange = { granted ->
                            scope.launch {
                                onToggleConsent(granted)
                                savedBanner = if (granted) "Insights consent granted" else "Insights consent withdrawn"
                            }
                        }
                    )
                }
                Text("Install ID: ${prefs.installationUuid}", style = MaterialTheme.typography.bodySmall)
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Cloud Backup & Account", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = when {
                        !cloudConfigured -> "Cloud sync not configured yet (add SUPABASE_URL & SUPABASE_ANON_KEY in local.properties)."
                        prefs.isGoogleLinked -> "Linked with Google (${prefs.supabaseUserId ?: "active"})"
                        prefs.supabaseUserId != null -> "Anonymous cloud backup active. Link Google to keep history across phones."
                        else -> "Offline mode — will sync automatically when online."
                    },
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = cloudConfigured,
                        onClick = {
                            scope.launch { savedBanner = onSyncNow() }
                        }
                    ) {
                        Text("Sync Now")
                    }
                    if (!prefs.isGoogleLinked) {
                        Button(
                            enabled = cloudConfigured,
                            onClick = {
                                scope.launch { savedBanner = onLinkGoogle() }
                            }
                        ) {
                            Text("Link Google")
                        }
                    }
                }
                OutlinedButton(
                    onClick = { showDeleteConfirm = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete My Cloud & Local Data")
                }
            }
        }

        savedBanner?.let {
            Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Account & Data?") },
            text = { Text("This permanently deletes your cloud transactions, consent logs, auth account, and local database.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        scope.launch { savedBanner = onDeleteAccount() }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete Permanently")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}
