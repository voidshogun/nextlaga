package com.example.eplmatchcenter.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import com.example.eplmatchcenter.widget.EplMatchCenterWidget

/** Triggers a re-render of every placed EPL Match Center widget. */
object EplWidgetUpdater {
    suspend fun updateAll(context: Context) {
        runCatching { EplMatchCenterWidget().updateAll(context.applicationContext) }
    }
}
