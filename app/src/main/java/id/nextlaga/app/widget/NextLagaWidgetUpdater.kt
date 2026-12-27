package id.nextlaga.app.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import id.nextlaga.app.widget.NextLagaWidget

/** Triggers a re-render of every placed EPL Match Center widget. */
object NextLagaWidgetUpdater {
    suspend fun updateAll(context: Context) {
        runCatching { NextLagaWidget().updateAll(context.applicationContext) }
    }
}
