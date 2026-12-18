package com.roastspend.app.ui.home

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.roastspend.app.data.local.UserPrefs
import com.roastspend.app.data.local.entity.RoastLogEntity
import com.roastspend.app.data.local.entity.TransactionEntity
import com.roastspend.app.domain.roast.RoastBannerNotifier
import com.roastspend.app.domain.roast.RoastResult
import com.roastspend.app.domain.roast.RoastTrigger
import com.roastspend.app.domain.roast.RoastVoiceProvider
import com.roastspend.app.domain.roast.VoicePlaybackOutcome
import com.roastspend.app.widget.QuickAddActivity
import com.roastspend.app.widget.WidgetStateCalculator
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    todaySpentPaise: Long,
    todayTransactions: List<TransactionEntity>,
    latestRoast: RoastLogEntity?,
    prefs: UserPrefs,
    voiceProvider: RoastVoiceProvider,
    bannerNotifier: RoastBannerNotifier,
    onUpdateMapping: suspend (clientTxId: String, merchantRaw: String, newLabel: String, newCategory: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var editingTx by remember { mutableStateOf<TransactionEntity?>(null) }
    var replayStatus by remember { mutableStateOf<String?>(null) }

    val pulse = WidgetStateCalculator.compute(
        todaySpentPaise = todaySpentPaise,
        dailyLimitPaise = prefs.dailyLimitPaise,
        latestRoastMessage = latestRoast?.message,
        presets = prefs.parsedPresets()
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(pulse.mood.bgHex))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(pulse.mood.badgeText, color = Color(pulse.mood.accentHex), style = MaterialTheme.typography.labelLarge)
                        Text(pulse.spentSubtext, color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodySmall)
                    }
                    Text(pulse.remainingText, color = Color.White, style = MaterialTheme.typography.headlineMedium)
                    LinearProgressIndicator(
                        progress = { pulse.burnPct / 100f },
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                        color = Color(pulse.mood.accentHex),
                        trackColor = Color(0x33FFFFFF)
                    )
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = latestRoast?.let { "Live Roast (${it.triggerType})" } ?: "Live Roast",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(pulse.roastLine, style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val roast = RoastResult(
                                    trigger = latestRoast?.triggerType?.let {
                                        runCatching { RoastTrigger.valueOf(it) }.getOrNull()
                                    } ?: RoastTrigger.CHILL_SAVE,
                                    message = pulse.roastLine,
                                    audioClipName = latestRoast?.audioClipName ?: "roast_te_normal_chill_save_01"
                                )
                                scope.launch {
                                    when (val res = voiceProvider.playRoast(roast, prefs)) {
                                        is VoicePlaybackOutcome.Played -> replayStatus = "Playing ${res.clipName}"
                                        is VoicePlaybackOutcome.FallbackRequired -> {
                                            bannerNotifier.showFallbackBanner(roast)
                                            replayStatus = "Text fallback (${res.reason})"
                                        }
                                    }
                                }
                            }
                        ) {
                            Text("Replay Voice")
                        }
                        Button(
                            onClick = {
                                context.startActivity(Intent(context, QuickAddActivity::class.java))
                            }
                        ) {
                            Text("+ Quick Add")
                        }
                    }
                    replayStatus?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                }
            }
        }

        item {
            Text("Today's Transactions (${todayTransactions.size})", style = MaterialTheme.typography.titleMedium)
        }

        if (todayTransactions.isEmpty()) {
            item {
                Text(
                    "No transactions logged today yet. Tap + Quick Add or pay via UPI.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        } else {
            items(todayTransactions, key = { it.clientTxId }) { tx ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editingTx = tx }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(tx.label, style = MaterialTheme.typography.titleSmall)
                            Text("${tx.category} • ${tx.timeBucket} • Tap to edit", style = MaterialTheme.typography.bodySmall)
                        }
                        Text("₹${tx.amountPaise / 100L}", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }

    editingTx?.let { tx ->
        EditMappingDialog(
            tx = tx,
            onDismiss = { editingTx = null },
            onSave = { newLabel, newCategory ->
                scope.launch {
                    onUpdateMapping(tx.clientTxId, tx.merchantRaw, newLabel, newCategory)
                    editingTx = null
                }
            }
        )
    }
}

@Composable
private fun EditMappingDialog(
    tx: TransactionEntity,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var label by remember(tx) { mutableStateOf(tx.label) }
    var category by remember(tx) { mutableStateOf(tx.category) }
    val categories = listOf("TEA_SNACKS", "FOOD", "TRANSPORT", "SHOPPING", "BILLS", "OTHER")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Fix Label & Category") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Label") },
                    singleLine = true
                )
                categories.chunked(3).forEach { rowCats ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        rowCats.forEach { cat ->
                            FilterChip(
                                selected = category == cat,
                                onClick = { category = cat },
                                label = { Text(cat.replace("_", " "), style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(label, category) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
