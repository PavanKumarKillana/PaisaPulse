package com.roastspend.app.widget

import android.content.Context
import android.content.Intent
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.updateAll
import com.roastspend.app.RoastSpendApp
import com.roastspend.app.domain.parser.TransactionSource

class LogPresetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val label = parameters[PARAM_LABEL] ?: return
        val amountPaise = parameters[PARAM_AMOUNT_PAISE] ?: return
        val category = parameters[PARAM_CATEGORY] ?: "OTHER"

        val app = context.applicationContext as? RoastSpendApp ?: return
        app.container.spendRepository.recordManualSpend(
            amountPaise = amountPaise,
            label = label,
            category = category,
            source = TransactionSource.WIDGET_PRESET
        )
        SpendPulseWidget().updateAll(context)
    }

    companion object {
        val PARAM_LABEL = ActionParameters.Key<String>("preset_label")
        val PARAM_AMOUNT_PAISE = ActionParameters.Key<Long>("preset_amount_paise")
        val PARAM_CATEGORY = ActionParameters.Key<String>("preset_category")
    }
}

class OpenQuickAddAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val intent = Intent(context, QuickAddActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
