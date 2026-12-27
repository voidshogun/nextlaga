package id.nextlaga.app.widget

import android.content.Context
import androidx.glance.appwidget.updateAll

/** Triggers a re-render of every placed NextLaga widget. */
object NextLagaWidgetUpdater {
    suspend fun updateAll(context: Context) {
        val app = context.applicationContext
        runCatching { NextLagaWidget().updateAll(app) }
        runCatching { NextLagaStandingsWidget().updateAll(app) }
        runCatching { NextLagaCountdownWidget().updateAll(app) }
    }
}
