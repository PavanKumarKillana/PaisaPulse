package com.roastspend.app.ui.home

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roastspend.app.data.local.PresetChip
import com.roastspend.app.data.local.UserPrefs
import com.roastspend.app.data.local.entity.RoastLogEntity
import com.roastspend.app.data.local.entity.TransactionEntity
import com.roastspend.app.domain.roast.RoastBannerNotifier
import com.roastspend.app.domain.roast.RoastResult
import com.roastspend.app.domain.roast.RoastTrigger
import com.roastspend.app.domain.roast.RoastVoiceProvider
import com.roastspend.app.domain.roast.VoicePlaybackOutcome
import com.roastspend.app.ui.theme.categoryEmoji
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
    onQuickPresetTap: suspend (PresetChip) -> Unit,
    onUpdateMapping: suspend (clientTxId: String, merchantRaw: String, newLabel: String, newCategory: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var editingTx by remember { mutableStateOf<TransactionEntity?>(null) }
    var replayStatus by remember(latestRoast?.id) { mutableStateOf<String?>(null) }

    val activeRoast = if (todayTransactions.isNotEmpty()) latestRoast else null
    val pulse = WidgetStateCalculator.compute(
        todaySpentPaise = todaySpentPaise,
        dailyLimitPaise = prefs.dailyLimitPaise,
        latestRoastMessage = activeRoast?.message,
        presets = prefs.parsedPresets()
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "PaisaPulse",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "Daily UPI & Expense Tracker",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = { context.startActivity(Intent(context, QuickAddActivity::class.java)) },
                    shape = RoundedCornerShape(50)
                ) {
                    Text("+ Quick Add", fontWeight = FontWeight.Bold)
                }
            }
        }

        item {
            val bgColor = Color(pulse.mood.bgHex)
            val accentColor = Color(pulse.mood.accentHex)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(bgColor, Color(0xFF0F172A))
                        )
                    )
                    .padding(20.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = accentColor.copy(alpha = 0.2f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = pulse.mood.badgeText,
                                color = accentColor,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        Text(
                            text = "${pulse.burnPct}% used",
                            color = Color(0xFFE2E8F0),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Text(
                        text = pulse.remainingText,
                        color = Color.White,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.ExtraBold
                    )

                    LinearProgressIndicator(
                        progress = { pulse.burnPct / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(50)),
                        color = accentColor,
                        trackColor = Color.White.copy(alpha = 0.16f)
                    )

                    Text(
                        text = pulse.spentSubtext,
                        color = Color(0xFFCBD5E1),
                        style = MaterialTheme.typography.bodySmall
                    )

                    prefs.approxBalancePaise?.let { balPaise ->
                        val balRupees = balPaise / 100L
                        val dailyRupees = (prefs.dailyLimitPaise / 100L).coerceAtLeast(1L)
                        val daysCover = (balRupees / dailyRupees).coerceAtLeast(0L)
                        val ratioText = when {
                            balPaise <= 0L -> "Est. balance depleted"
                            balPaise <= prefs.dailyLimitPaise -> "Tight vs daily budget (~$daysCover day cover)"
                            else -> "~$daysCover days at daily budget"
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Approx. Balance: ~₹$balRupees (est.)",
                                color = Color(0xFFE2E8F0),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = ratioText,
                                color = if (balPaise <= prefs.dailyLimitPaise) Color(0xFFFBBF24) else Color(0xFF94A3B8),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Daily Insight",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        activeRoast?.let {
                            Text(
                                text = it.triggerType.replace("_", " "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Text(
                        text = activeRoast?.message ?: "Log a spend or pay via UPI to get your first voice insight.",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            shape = RoundedCornerShape(50),
                            enabled = activeRoast != null,
                            onClick = {
                                val roast = RoastResult(
                                    trigger = activeRoast?.triggerType?.let {
                                        runCatching { RoastTrigger.valueOf(it) }.getOrNull()
                                    } ?: RoastTrigger.CHILL_SAVE,
                                    message = pulse.roastLine,
                                    audioClipName = activeRoast?.audioClipName ?: "roast_te_normal_chill_save_01"
                                )
                                scope.launch {
                                    when (val res = voiceProvider.playRoast(roast, prefs, bypassCooldown = true)) {
                                        is VoicePlaybackOutcome.Played -> replayStatus = "Playing voice note"
                                        is VoicePlaybackOutcome.FallbackRequired -> {
                                            bannerNotifier.showFallbackBanner(roast)
                                            replayStatus = when (res.reason) {
                                                "VOICE_DISABLED" -> "Voice is turned off in Settings"
                                                "QUIET_HOURS" -> "Muted during Quiet Hours"
                                                "SILENT_OR_DND" -> "Phone is on Silent or DND"
                                                else -> "Showing text alert"
                                            }
                                        }
                                    }
                                }
                            }
                        ) {
                            Text("Listen Again")
                        }
                        replayStatus?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Quick Log",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(pulse.presets) { preset ->
                        Button(
                            onClick = { scope.launch { onQuickPresetTap(preset) } },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                        ) {
                            Text("${categoryEmoji(preset.category)} ${preset.label} ₹${preset.amountPaise / 100L}")
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "Today's Spends (${todayTransactions.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (todayTransactions.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("No spends logged today", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "Tap a preset above or pay via PhonePe, GPay, or Paytm — PaisaPulse records it automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(todayTransactions, key = { it.clientTxId }) { tx ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editingTx = tx },
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .padding(14.dp)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.background),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(categoryEmoji(tx.category), fontSize = 18.sp)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(tx.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${tx.transactionType} • ${tx.category.replace("_", " ")} • ${tx.timeBucket} • Tap to edit",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = if (tx.transactionType == "CREDIT") "+₹${tx.amountPaise / 100L}" else "−₹${tx.amountPaise / 100L}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (tx.transactionType == "CREDIT") MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                        )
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
