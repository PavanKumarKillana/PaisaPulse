package com.roastspend.app.widget

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.roastspend.app.RoastSpendApp
import com.roastspend.app.domain.parser.TransactionSource
import com.roastspend.app.ui.theme.RoastSpendTheme
import kotlinx.coroutines.launch

class QuickAddActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as RoastSpendApp).container
        val categories = listOf("TEA_SNACKS", "FOOD", "TRANSPORT", "SHOPPING", "OTHER")

        setContent {
            RoastSpendTheme {
                val scope = rememberCoroutineScope()
                var amountText by remember { mutableStateOf("") }
                var labelText by remember { mutableStateOf("") }
                var selectedCategory by remember { mutableStateOf("OTHER") }
                var errorMsg by remember { mutableStateOf<String?>(null) }

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text("Quick Add Spend", style = MaterialTheme.typography.titleLarge)
                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedTextField(
                            value = amountText,
                            onValueChange = { amountText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                            label = { Text("Amount (₹)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))

                        OutlinedTextField(
                            value = labelText,
                            onValueChange = { labelText = it },
                            label = { Text("What was it for? (e.g., Tea)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(10.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            categories.take(3).forEach { cat ->
                                FilterChip(
                                    selected = selectedCategory == cat,
                                    onClick = { selectedCategory = cat },
                                    label = { Text(cat.replace("_", " ")) }
                                )
                            }
                        }

                        errorMsg?.let {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = { finish() }) {
                                Text("Cancel")
                            }
                            Button(
                                onClick = {
                                    val rupees = amountText.toDoubleOrNull()
                                    if (rupees == null || rupees <= 0.0) {
                                        errorMsg = "Enter a valid amount"
                                        return@Button
                                    }
                                    val paise = (rupees * 100.0).toLong()
                                    val label = labelText.trim().ifEmpty { "Quick Spend" }
                                    scope.launch {
                                        container.spendRepository.recordManualSpend(
                                            amountPaise = paise,
                                            label = label,
                                            category = selectedCategory,
                                            source = TransactionSource.QUICK_ADD
                                        )
                                        finish()
                                    }
                                }
                            ) {
                                Text("Save")
                            }
                        }
                    }
                }
            }
        }
    }
}
