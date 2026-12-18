package com.roastspend.app.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.roastspend.app.MainActivity
import com.roastspend.app.RoastSpendApp
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.ZoneId

class SpendPulseWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(COMPACT_4X1, HERO_4X2)
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as RoastSpendApp
        val container = app.container

        // Compute day boundary dynamically at render time
        val startOfDayMs = LocalDate.now(ZoneId.systemDefault())
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

        val todaySpentPaise = container.database.transactionDao().getTodaySpentPaiseOnce(startOfDayMs)
        val prefs = container.userPreferences.prefsFlow.first()
        val latestRoast = container.database.roastLogDao().observeLatest().first()

        val uiState = WidgetStateCalculator.compute(
            todaySpentPaise = todaySpentPaise,
            dailyLimitPaise = prefs.dailyLimitPaise,
            latestRoastMessage = latestRoast?.message,
            presets = prefs.parsedPresets()
        )

        provideContent {
            val size = LocalSize.current
            if (size.height < 100.dp) {
                CompactWidgetContent(uiState)
            } else {
                HeroWidgetContent(uiState)
            }
        }
    }

    @Composable
    private fun CompactWidgetContent(state: WidgetUiState) {
        val bg = Color(state.mood.bgHex)
        val accent = Color(state.mood.accentHex)
        Row(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(bg)
                .cornerRadius(16.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = state.remainingText,
                style = TextStyle(
                    color = ColorProvider(Color.White),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            )
            Spacer(modifier = GlanceModifier.width(8.dp))
            Text(
                text = state.mood.badgeText,
                style = TextStyle(color = ColorProvider(accent), fontSize = 12.sp, fontWeight = FontWeight.Medium),
                modifier = GlanceModifier.defaultWeight()
            )
            Box(
                modifier = GlanceModifier
                    .background(accent)
                    .cornerRadius(10.dp)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .clickable(actionRunCallback<OpenQuickAddAction>())
            ) {
                Text(
                    text = "+",
                    style = TextStyle(color = ColorProvider(Color.White), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                )
            }
        }
    }

    @Composable
    private fun HeroWidgetContent(state: WidgetUiState) {
        val bg = Color(state.mood.bgHex)
        val accent = Color(state.mood.accentHex)
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(bg)
                .cornerRadius(18.dp)
                .padding(12.dp)
                .clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = state.mood.badgeText,
                    style = TextStyle(
                        color = ColorProvider(accent),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    modifier = GlanceModifier.defaultWeight()
                )
                Text(
                    text = state.spentSubtext,
                    style = TextStyle(color = ColorProvider(Color(0xFFD1D5DB)), fontSize = 11.sp)
                )
            }

            Spacer(modifier = GlanceModifier.height(2.dp))

            Text(
                text = state.remainingText,
                style = TextStyle(
                    color = ColorProvider(Color.White),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
            )

            Spacer(modifier = GlanceModifier.height(4.dp))

            Text(
                text = state.roastLine,
                maxLines = 2,
                style = TextStyle(color = ColorProvider(Color(0xFFF3F4F6)), fontSize = 12.sp)
            )

            Spacer(modifier = GlanceModifier.height(8.dp))

            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                state.presets.forEach { preset ->
                    Box(
                        modifier = GlanceModifier
                            .background(Color(0x33FFFFFF))
                            .cornerRadius(10.dp)
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                            .clickable(
                                actionRunCallback<LogPresetAction>(
                                    actionParametersOf(
                                        LogPresetAction.PARAM_LABEL to preset.label,
                                        LogPresetAction.PARAM_AMOUNT_PAISE to preset.amountPaise,
                                        LogPresetAction.PARAM_CATEGORY to preset.category
                                    )
                                )
                            )
                    ) {
                        Text(
                            text = "${preset.label} ₹${preset.amountPaise / 100L}",
                            style = TextStyle(
                                color = ColorProvider(Color.White),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        )
                    }
                    Spacer(modifier = GlanceModifier.width(6.dp))
                }

                Spacer(modifier = GlanceModifier.defaultWeight())

                Box(
                    modifier = GlanceModifier
                        .background(accent)
                        .cornerRadius(10.dp)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .clickable(actionRunCallback<OpenQuickAddAction>())
                ) {
                    Text(
                        text = "+",
                        style = TextStyle(
                            color = ColorProvider(Color.White),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }
        }
    }

    companion object {
        private val COMPACT_4X1 = DpSize(250.dp, 48.dp)
        private val HERO_4X2 = DpSize(250.dp, 130.dp)
    }
}

class SpendPulseWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SpendPulseWidget()
}
