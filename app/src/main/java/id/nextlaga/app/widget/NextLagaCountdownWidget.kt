package id.nextlaga.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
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
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import id.nextlaga.app.di.ServiceLocator
import id.nextlaga.app.domain.model.League
import id.nextlaga.app.domain.model.Leagues
import id.nextlaga.app.domain.model.Match
import id.nextlaga.app.domain.model.MatchStatus
import id.nextlaga.app.domain.time.WibClock
import id.nextlaga.app.ui.MainActivity
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.format.DateTimeFormatter
import java.util.Locale

// ---------------------------------------------------------------------------
// Snapshot
// ---------------------------------------------------------------------------

/** Everything the 2x2 countdown widget renders, from local caches only. */
private data class CountdownWidgetData(
    val favoriteTeamId: String,
    val league: League,
    /** Next round number from the standings (played + 1), or null. */
    val matchday: Int?,
    val nextMatch: Match?,
    val masked: Boolean,
    /** Favorite club's last-5 form as "W-W-D-W-W", or null. */
    val formString: String?,
) {
    companion object {
        suspend fun load(context: Context): CountdownWidgetData {
            ServiceLocator.init(context)
            val useCases = ServiceLocator.useCases
            val settings = ServiceLocator.settingsRepository
            val favorite = useCases.favorite()
            val league = Leagues.byId(settings.favoriteTeamLeagueId.first())
            val nextMatch = favorite.nextMatch
            val spoilerFree = settings.spoilerFreeMode.first()
            val revealed = settings.revealedEventIds.first()
            val favoriteEntry = useCases.standings().favoriteEntry
            val matchday = favoriteEntry
                ?.let { (it.played + 1).coerceIn(1, league.totalRounds ?: 38) }
            val formString = favoriteEntry?.form
                ?.filter { !it.isWhitespace() }
                ?.takeLast(5)
                ?.chunked(1)
                ?.joinToString("-")
            // Warm the crest cache for both clubs (no bundled badge case).
            nextMatch?.let {
                WidgetDataProvider.prefetchEspnBadges(
                    context,
                    listOf(
                        it.homeTeam.id to it.homeTeam.name,
                        it.awayTeam.id to it.awayTeam.name,
                    ),
                )
            }
            return CountdownWidgetData(
                favoriteTeamId = favorite.teamId,
                league = league,
                matchday = matchday,
                nextMatch = nextMatch,
                masked = WidgetDataProvider.nextMatchMasked(nextMatch, spoilerFree, revealed),
                formString = formString,
            )
        }
    }

    /** "EPL · MW 18" for leagues, the short code alone for cups ("UCL"). */
    val competitionBadge: String
        get() = if (!league.isCup && matchday != null) {
            "${league.shortCode} · MW $matchday"
        } else {
            league.shortCode
        }
}

// ---------------------------------------------------------------------------
// Widget + receiver
// ---------------------------------------------------------------------------

/**
 * NextLaga countdown companion widget (2x2) - the favorite club's next match
 * with a 1-tap late-night alarm, live score and post-match result states.
 */
class NextLagaCountdownWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(
        setOf(
            DpSize(110.dp, 110.dp), // 2x2 compact
            DpSize(180.dp, 110.dp), // wide 2x2
        ),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = CountdownWidgetData.load(context)
        provideContent {
            GlanceTheme {
                CountdownRoot(data)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Layout
// ---------------------------------------------------------------------------

@Composable
private fun CountdownRoot(data: CountdownWidgetData) {
    val context = LocalContext.current
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ColorProvider(WidgetBg))
            .cornerRadius(20.dp)
            .padding(10.dp)
            .clickable(actionStartActivity(Intent(context, MainActivity::class.java))),
    ) {
        Column(
            modifier = GlanceModifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CountdownTopBar(data)
            Spacer(GlanceModifier.defaultWeight())
            CountdownCenter(data)
            Spacer(GlanceModifier.defaultWeight())
            CountdownBottom(data)
        }
    }
}

/** Top utility row: NL monogram, competition badge, optional ⏰ alarm button. */
@Composable
private fun CountdownTopBar(data: CountdownWidgetData) {
    Row(
        modifier = GlanceModifier.fillMaxWidth().height(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = GlanceModifier
                .size(16.dp)
                .background(ColorProvider(WidgetAccent))
                .cornerRadius(4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "NL",
                style = TextStyle(
                    color = ColorProvider(WidgetOnAccent),
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp,
                ),
            )
        }
        Spacer(GlanceModifier.width(4.dp))
        Text(
            text = data.competitionBadge,
            style = TextStyle(
                color = ColorProvider(WidgetAccent),
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp,
            ),
            modifier = GlanceModifier.defaultWeight(),
            maxLines = 1,
        )
        val next = data.nextMatch
        val kickoff = next?.kickoffUtc
        if (next != null && next.status == MatchStatus.SCHEDULED && kickoff != null) {
            val lateNight = WidgetDataProvider.isLateNightKickoff(kickoff)
            val within24h = Duration.between(WibClock.now(), kickoff) <= Duration.ofHours(24)
            if (lateNight || within24h) {
                val alarmAt = kickoff.minusSeconds(600).atZone(WibClock.ZONE)
                HeroIconButton(
                    glyph = "⏰",
                    action = actionRunCallback<SetKickoffAlarmAction>(
                        actionParametersOf(
                            PIX_ALARM_HOUR to alarmAt.hour,
                            PIX_ALARM_MINUTE to alarmAt.minute,
                            PIX_ALARM_MESSAGE to "NextLaga: ${next.homeTeam.name} vs ${next.awayTeam.name}",
                        ),
                    ),
                )
            }
        }
    }
}

/** Center matchup: home crest/code - vs - away crest/code. */
@Composable
private fun CountdownCenter(data: CountdownWidgetData) {
    val next = data.nextMatch
    if (next == null) {
        Text(
            text = "No upcoming match",
            style = TextStyle(color = ColorProvider(WidgetTextSecondary), fontSize = 10.sp),
        )
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Spacer(GlanceModifier.defaultWeight())
        HeroTeam(next.homeTeam, data.favoriteTeamId, 26.dp)
        Spacer(GlanceModifier.width(8.dp))
        Text(
            text = "vs",
            style = TextStyle(color = ColorProvider(WidgetTextSecondary), fontSize = 9.sp),
        )
        Spacer(GlanceModifier.width(8.dp))
        HeroTeam(next.awayTeam, data.favoriteTeamId, 26.dp)
        Spacer(GlanceModifier.defaultWeight())
    }
}

/** Bottom focus block: masked warning, live score+clock, final score, or kickoff. */
@Composable
private fun CountdownBottom(data: CountdownWidgetData) {
    val next = data.nextMatch
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            next == null -> Text(
                text = " ",
                style = TextStyle(color = ColorProvider(WidgetTextSecondary), fontSize = 9.sp),
            )
            data.masked -> Text(
                text = if (next.isFinished) "FT · TAP TO REVEAL" else "LIVE · HIDDEN",
                style = TextStyle(
                    color = ColorProvider(WidgetWarning),
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                ),
                maxLines = 1,
            )
            next.status == MatchStatus.POSTPONED -> Text(
                text = "Postponed",
                style = TextStyle(
                    color = ColorProvider(WidgetWarning),
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                ),
            )
            next.isLive && next.hasScore -> {
                Text(
                    text = "${next.homeScore} - ${next.awayScore}",
                    style = TextStyle(
                        color = ColorProvider(WidgetLive),
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    ),
                )
                if (!next.clock.isNullOrBlank()) {
                    Text(
                        text = next.clock!!,
                        style = TextStyle(color = ColorProvider(WidgetLive), fontSize = 9.5.sp),
                    )
                }
            }
            next.isLive -> Text(
                text = "LIVE",
                style = TextStyle(
                    color = ColorProvider(WidgetLive),
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                ),
            )
            next.isFinished && next.hasScore -> Text(
                text = "${next.homeScore} - ${next.awayScore}",
                style = TextStyle(
                    color = ColorProvider(WidgetTextPrimary),
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                ),
            )
            next.kickoffUtc != null -> {
                val ko = next.kickoffUtc!!
                Text(
                    text = DateTimeFormatter.ofPattern("HH:mm 'WIB'", Locale.ENGLISH)
                        .withZone(WibClock.ZONE)
                        .format(ko),
                    style = TextStyle(
                        color = ColorProvider(WidgetTextPrimary),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    ),
                )
                val countdown = indonesianCountdown(ko)
                val line = when {
                    countdown != null && data.formString != null -> "$countdown · ${data.formString}"
                    countdown != null -> countdown
                    else -> null
                }
                if (line != null) {
                    Text(
                        text = line,
                        style = TextStyle(color = ColorProvider(WidgetAccent), fontSize = 9.5.sp),
                        maxLines = 1,
                    )
                }
            }
            else -> Text(
                text = "TBC",
                style = TextStyle(color = ColorProvider(WidgetTextSecondary), fontSize = 10.sp),
            )
        }
    }
}
