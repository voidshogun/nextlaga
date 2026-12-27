package id.nextlaga.app.widget

import androidx.glance.appwidget.GlanceAppWidgetReceiver

/** System receiver hosting the NextLaga countdown widget. */
class NextLagaCountdownWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = NextLagaCountdownWidget()
}
