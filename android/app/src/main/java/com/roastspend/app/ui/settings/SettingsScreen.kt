package com.roastspend.app.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.roastspend.app.data.local.PresetChip
import com.roastspend.app.data.local.UserPrefs
import com.roastspend.app.domain.roast.RoastPersonality
import com.roastspend.app.domain.roast.VoiceMode
import com.roastspend.app.service.NotificationListenerHealth
import com.roastspend.app.ui.theme.ThemeMode
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    prefs: UserPrefs,
    listenerEnabled: Boolean,
    cloudConfigured: Boolean,
    onSaveBudgets: suspend (dailyPaise: Long, monthlyPaise: Long) -> Unit,
    onSaveVoice: suspend (
        enabled: Boolean,
        quietStart: Int,
        quietEnd: Int,
        voiceMode: VoiceMode,
        personality: RoastPersonality,
        roastNotificationsEnabled: Boolean
    ) -> Unit,
    onSaveTheme: suspend (ThemeMode) -> Unit,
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
    var voiceMode by remember(prefs.voiceMode) { mutableStateOf(prefs.voiceMode) }
    var personality by remember(prefs.roastPersonality) { mutableStateOf(prefs.roastPersonality) }
    var roastNotifsEnabled by remember(prefs.roastNotificationsEnabled) { mutableStateOf(prefs.roastNotificationsEnabled) }
    var quietStart by remember(prefs.quietStartHour) { mutableStateOf(prefs.quietStartHour) }
    var quietEnd by remember(prefs.quietEndHour) { mutableStateOf(prefs.quietEndHour) }
    val presets = remember(prefs.presetChipsJson) { prefs.parsedPresets() }
    var p0Label by remember(presets) { mutableStateOf(presets.getOrNull(0)?.label ?: "Tea") }
    var p0Amt by remember(presets) { mutableStateOf(((presets.getOrNull(0)?.amountPaise ?: 2000L) / 100L).toString()) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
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
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)

        statusBanner?.let { msg ->
            Surface(
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = msg,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // 1. ACCOUNT SECTION
        SectionHeader(icon = Icons.Rounded.AccountCircle, title = "Account")
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val accountStatus = when {
                    !cloudConfigured -> "Local Only (Offline)"
                    prefs.isGoogleLinked -> "Google Account Linked"
                    prefs.supabaseUserId != null -> "Anonymous Cloud Account"
                    else -> "Anonymous (Pending First Sync)"
                }
                Text(accountStatus, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    text = when {
                        !cloudConfigured -> "Your spending history is stored safely on this device."
                        prefs.isGoogleLinked -> "Auto-backup is active. Your history is recoverable across devices."
                        else -> "Auto-backup is active anonymously. Link a Google account so you never lose history if you switch phones."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (cloudConfigured && !prefs.isGoogleLinked) {
                        Button(
                            onClick = { scope.launch { statusBanner = onLinkGoogle() } },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Link Google Account")
                        }
                    }
                    if (cloudConfigured) {
                        OutlinedButton(
                            onClick = { scope.launch { statusBanner = onSyncNow() } }
                        ) {
                            Text("Sync Now")
                        }
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Help improve spending insights", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Optional (default OFF). App works fully if declined.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = prefs.insightsConsent,
                        onCheckedChange = { granted ->
                            scope.launch {
                                onToggleConsent(granted)
                                statusBanner = if (granted) "Insights consent granted" else "Insights consent withdrawn"
                            }
                        }
                    )
                }

                HorizontalDivider()

                OutlinedButton(
                    onClick = { showDeleteConfirm = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Delete My Cloud & Local Data")
                }
            }
        }

        // 2. NOTIFICATIONS SECTION
        SectionHeader(icon = Icons.Rounded.Notifications, title = "Notifications")
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (listenerEnabled) "UPI Notification Access: Active" else "UPI Notification Access: Disabled",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Needed to automatically detect PhonePe, GPay, Paytm, BHIM, and bank SMS alerts locally.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!listenerEnabled) {
                    OutlinedButton(onClick = { context.startActivity(NotificationListenerHealth.settingsIntent()) }) {
                        Text("Open Notification Access Settings")
                    }
                }

                HorizontalDivider()

                Text(
                    text = if (postNotifGranted) "Roast Banner Permission: Allowed" else "Roast Banner Permission: Disabled",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Needed to show heads-up roast notifications after payments and when voice is muted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!postNotifGranted) {
                    OutlinedButton(onClick = { context.startActivity(NotificationListenerHealth.appNotificationSettingsIntent(context)) }) {
                        Text("Enable Roast Notifications")
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Show Roast Notifications", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Display a quick roast banner when you log or pay.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = roastNotifsEnabled,
                        onCheckedChange = { enabled ->
                            roastNotifsEnabled = enabled
                            scope.launch {
                                onSaveVoice(
                                    voiceEnabled,
                                    quietStart,
                                    quietEnd,
                                    voiceMode,
                                    personality,
                                    enabled
                                )
                                statusBanner = if (enabled) "Roast notifications enabled" else "Roast notifications muted"
                            }
                        }
                    )
                }
            }
        }

        // 3. APP PREFERENCES SECTION
        SectionHeader(icon = Icons.Rounded.Settings, title = "App Preferences")
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Roast Personality", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoastPersonality.entries.forEach { item ->
                        FilterChip(
                            selected = personality == item,
                            onClick = { personality = item },
                            label = { Text(item.displayName) }
                        )
                    }
                }
                Text(personality.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Play Voice Roasts", style = MaterialTheme.typography.titleSmall)
                    Switch(checked = voiceEnabled, onCheckedChange = { voiceEnabled = it })
                }
                Text("Voice Style", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = voiceMode == VoiceMode.FRUSTRATED,
                        onClick = { voiceMode = VoiceMode.FRUSTRATED },
                        label = { Text("Frustrated (Default)") }
                    )
                    FilterChip(
                        selected = voiceMode == VoiceMode.NORMAL,
                        onClick = { voiceMode = VoiceMode.NORMAL },
                        label = { Text("Normal") }
                    )
                }
                Text("Quiet Hours (Mute Voice at Night)", style = MaterialTheme.typography.titleSmall)
                val quietPresets = listOf(
                    Triple("Off", 0, 0),
                    Triple("11 PM – 7 AM", 23, 7),
                    Triple("10 PM – 6 AM", 22, 6),
                    Triple("12 AM – 7 AM", 0, 7)
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    quietPresets.forEach { (label, startH, endH) ->
                        FilterChip(
                            selected = quietStart == startH && quietEnd == endH,
                            onClick = {
                                quietStart = startH
                                quietEnd = endH
                                scope.launch {
                                    onSaveVoice(
                                        voiceEnabled,
                                        startH,
                                        endH,
                                        voiceMode,
                                        personality,
                                        roastNotifsEnabled
                                    )
                                    statusBanner = if (startH == endH) "Quiet hours turned off" else "Quiet hours: $label"
                                }
                            },
                            label = { Text(label) }
                        )
                    }
                }
                Button(
                    onClick = {
                        scope.launch {
                            onSaveVoice(
                                voiceEnabled,
                                quietStart,
                                quietEnd,
                                voiceMode,
                                personality,
                                roastNotifsEnabled
                            )
                            statusBanner = "Roast & voice preferences saved"
                        }
                    }
                ) {
                    Text("Save Roast & Voice")
                }

                HorizontalDivider()

                Text("Appearance", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = prefs.themeMode == mode,
                            onClick = {
                                scope.launch {
                                    onSaveTheme(mode)
                                    statusBanner = "Theme updated"
                                }
                            },
                            label = {
                                Text(
                                    when (mode) {
                                        ThemeMode.SYSTEM -> "System"
                                        ThemeMode.LIGHT -> "Light"
                                        ThemeMode.DARK -> "Dark"
                                    }
                                )
                            }
                        )
                    }
                }

                HorizontalDivider()

                Text("Budget Limits", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dailyRupees,
                        onValueChange = { dailyRupees = it.filter(Char::isDigit) },
                        label = { Text("Daily (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = monthlyRupees,
                        onValueChange = { monthlyRupees = it.filter(Char::isDigit) },
                        label = { Text("Monthly (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                Button(
                    onClick = {
                        val d = (dailyRupees.toLongOrNull() ?: 500L).coerceAtLeast(1L) * 100L
                        val m = (monthlyRupees.toLongOrNull() ?: 15000L).coerceAtLeast(1L) * 100L
                        scope.launch {
                            onSaveBudgets(d, m)
                            statusBanner = "Budgets saved"
                        }
                    }
                ) {
                    Text("Save Budgets")
                }

                HorizontalDivider()

                Text("First Widget Quick-Log Preset", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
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
                            statusBanner = "Widget preset updated"
                        }
                    }
                ) {
                    Text("Save Preset")
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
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
                        scope.launch { statusBanner = onDeleteAccount() }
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

@Composable
private fun SectionHeader(icon: ImageVector, title: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
    }
}
