package id.nextlaga.app.widget

import androidx.glance.appwidget.GlanceAppWidgetReceiver

/** System receiver hosting the NextLaga standings widget. */
class NextLagaStandingsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = NextLagaStandingsWidget()
}
