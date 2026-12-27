package id.nextlaga.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import id.nextlaga.app.ui.theme.NextLagaTheme
import id.nextlaga.app.widget.WidgetDeepLinks

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Widget deep links: poster share sheet + standings tab pre-selection.
        val posterEventId = intent?.getStringExtra(WidgetDeepLinks.EXTRA_POSTER_EVENT_ID)
            ?.takeIf { it.all { c -> c.isDigit() } }
        val standingsLeague = intent?.getStringExtra(WidgetDeepLinks.EXTRA_STANDINGS_LEAGUE)
        setContent {
            NextLagaTheme {
                NextLagaApp(
                    openPosterEventId = posterEventId,
                    standingsLeagueId = standingsLeague,
                )
            }
        }
    }
}
