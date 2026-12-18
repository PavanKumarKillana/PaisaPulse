package com.roastspend.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.roastspend.app.service.NotificationListenerHealth
import java.time.LocalDate
import java.time.ZoneId

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as RoastSpendApp).container

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var installUuid by remember { mutableStateOf("Initializing...") }
                    var listenerEnabled by remember {
                        mutableStateOf(NotificationListenerHealth.isEnabled(this))
                    }
                    val lifecycleOwner = LocalLifecycleOwner.current

                    DisposableEffect(lifecycleOwner) {
                        val observer = LifecycleEventObserver { _, event ->
                            if (event == Lifecycle.Event.ON_RESUME) {
                                listenerEnabled = NotificationListenerHealth.isEnabled(this@MainActivity)
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(observer)
                        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                    }

                    val startOfDayMs = remember {
                        LocalDate.now(ZoneId.systemDefault())
                            .atStartOfDay(ZoneId.systemDefault())
                            .toInstant()
                            .toEpochMilli()
                    }
                    val todaySpentPaise by container.database
                        .transactionDao()
                        .observeTodaySpentPaise(startOfDayMs)
                        .collectAsState(initial = 0L)

                    LaunchedEffect(Unit) {
                        installUuid = container.userPreferences.getOrCreateInstallationUuid()
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "RoastSpend V1 (Offline Ready)",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = "Install ID: $installUuid",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                        Text(
                            text = "Today spent: ₹${todaySpentPaise / 100}",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 16.dp)
                        )

                        Spacer(modifier = Modifier.height(24.dp))

                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = if (listenerEnabled) {
                                        "UPI Detection: Active"
                                    } else {
                                        "UPI Detection: Disabled"
                                    },
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = if (listenerEnabled) {
                                        "Listening locally for PhonePe, GPay, Paytm, BHIM, and Messages payment alerts."
                                    } else {
                                        "Enable Notification Access so RoastSpend can detect UPI payment alerts locally. Raw notification text, account numbers, and phone numbers are never uploaded."
                                    },
                                    style = MaterialTheme.typography.bodySmall
                                )
                                if (!listenerEnabled) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Button(
                                        onClick = {
                                            startActivity(NotificationListenerHealth.settingsIntent())
                                        }
                                    ) {
                                        Text("Enable Notification Access")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
