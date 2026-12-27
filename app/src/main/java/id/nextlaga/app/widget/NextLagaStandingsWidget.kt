package id.nextlaga.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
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
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.glance.state.PreferencesGlanceStateDefinition
import id.nextlaga.app.di.ServiceLocator
import id.nextlaga.app.domain.model.League
import id.nextlaga.app.domain.model.Leagues
import id.nextlaga.app.domain.model.Match
import id.nextlaga.app.domain.model.StandingsEntry
import id.nextlaga.app.domain.model.toDomain
import id.nextlaga.app.ui.MainActivity
import kotlinx.coroutines.flow.first

private val PREF_STANDINGS_LEAGUE = stringPreferencesKey("standings_league")
private val PIX_CYCLE_DIRECTION = ActionParameters.Key<Int>("cycle_direction")

// Qualification-zone colors for the 2.5dp row accent bar.
private val ZoneUcl = Color(0xFF3B82F6)
private val ZoneUel = Color(0xFFF59E0B)
private val ZoneRelegation = Color(0xFFFF5C6E)

// ---------------------------------------------------------------------------
// Snapshot
// ---------------------------------------------------------------------------

/**
 * Everything the standings widget renders: the followed league list plus the
 * cached table per league (all disk reads - zero network in the widget
 * process). Cycling works offline because every table is pre-loaded.
 */
private data class StandingsWidgetState(
    val favoriteTeamId: String,
    val defaultLeagueId: String,
    val leagues: List<League>,
    val tables: Map<String, List<StandingsEntry>>,
    /** Cached live matches with scores, grouped by league slug (rank deltas). */
    val liveMatchesByLeague: Map<String, List<Match>>,
) {
    companion object {
        suspend fun load(context: Context): StandingsWidgetState {
            ServiceLocator.init(context)
            val settings = ServiceLocator.settingsRepository
            val repository = ServiceLocator.repository
            val favoriteTeamId = settings.favoriteTeamId.first()
            val favoriteLeagueId = settings.favoriteTeamLeagueId.first()
            val followed = (settings.followedLeagueIds.first() + favoriteLeagueId)
                .filter { it in Leagues.ids }
                .distinct()
                .sorted()
            val tables = followed.associateWith { slug ->
                repository.cachedStandings(slug)?.rows.orEmpty()
                    .mapNotNull { it.toDomain() }
                    .sortedBy { it.rank }
            }
            val liveByLeague = repository.cachedMultiToday()?.matches.orEmpty()
                .mapNotNull { it.toDomain() }
                .filter { it.isLive && it.hasScore && it.leagueSlug != null }
                .groupBy { it.leagueSlug!! }
            return StandingsWidgetState(
                favoriteTeamId = favoriteTeamId,
                defaultLeagueId = favoriteLeagueId,
                leagues = followed.map { Leagues.byId(it) },
                tables = tables,
                liveMatchesByLeague = liveByLeague,
            )
        }
    }
}

/**
 * Live rank projection: points from the league's cached live matches are
 * added on top of the table (+3 win / +1 draw per side), then the table is
 * re-sorted. Returns projectedRank per team id, or empty when nothing is live.
 */
private fun projectedRanks(table: List<StandingsEntry>, live: List<Match>): Map<String, Int> {
    if (live.isEmpty() || table.isEmpty()) return emptyMap()
    val bonus = mutableMapOf<String, Int>()
    live.forEach { m ->
        val hs = m.homeScore ?: return@forEach
        val asScore = m.awayScore ?: return@forEach
        val homePts = if (hs > asScore) 3 else if (hs == asScore) 1 else 0
        val awayPts = if (asScore > hs) 3 else if (hs == asScore) 1 else 0
        if (homePts > 0) bonus[m.homeTeam.id] = (bonus[m.homeTeam.id] ?: 0) + homePts
        if (awayPts > 0) bonus[m.awayTeam.id] = (bonus[m.awayTeam.id] ?: 0) + awayPts
    }
    if (bonus.isEmpty()) return emptyMap()
    val projected = table.sortedWith(
        compareByDescending<StandingsEntry> { it.points + (bonus[it.team.id] ?: 0) }
            .thenByDescending { it.goalDifference }
            .thenByDescending { it.goalsFor }
            .thenBy { it.team.name },
    )
    val ranks = mutableMapOf<String, Int>()
    projected.forEachIndexed { idx, entry -> ranks[entry.team.id] = idx + 1 }
    return ranks
}

/** Zone accent color from the provider's qualification text. */
private fun zoneColor(entry: StandingsEntry): Color = when {
    entry.qualification?.contains("Champions", ignoreCase = true) == true -> ZoneUcl
    entry.qualification?.contains("Europa", ignoreCase = true) == true -> ZoneUel
    entry.qualification?.contains("Relegation", ignoreCase = true) == true -> ZoneRelegation
    else -> Color.Transparent
}

private fun gdLabel(gd: Int): String = if (gd > 0) "+$gd" else gd.toString()

// ---------------------------------------------------------------------------
// Widget + receiver
// ---------------------------------------------------------------------------

/**
 * NextLaga standings companion widget (4x2) - a live contextual table window
 * around the favorite club (or the top-5 when the favorite is absent), with
 * an in-widget league cycle (< / >) and live rank-delta arrows.
 */
class NextLagaStandingsWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(
        setOf(
            DpSize(250.dp, 110.dp), // 4x2 compact: 5-row window
            DpSize(320.dp, 240.dp), // tall: 10-row window
        ),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val state = StandingsWidgetState.load(context)
        val prefs = runCatching {
            getAppWidgetState(context, PreferencesGlanceStateDefinition, id)
        }.getOrNull()
        val savedSlug = prefs?.get(PREF_STANDINGS_LEAGUE)
        provideContent {
            GlanceTheme {
                val tall = LocalSize.current.height >= 240.dp
                val slug = savedSlug
                    ?.takeIf { s -> state.leagues.any { it.id == s } }
                    ?: state.leagues.firstOrNull { it.id == state.defaultLeagueId }?.id
                    ?: state.leagues.firstOrNull()?.id
                StandingsRoot(state, slug, tall)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Layout
// ---------------------------------------------------------------------------

@Composable
private fun StandingsRoot(state: StandingsWidgetState, slug: String?, tall: Boolean) {
    val context = LocalContext.current
    val league = state.leagues.firstOrNull { it.id == slug } ?: Leagues.ALL.first()
    val table = state.tables[slug].orEmpty()
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ColorProvider(WidgetBg))
            .cornerRadius(20.dp)
            .padding(horizontal = 10.dp, vertical = 9.dp)
            .clickable(
                actionStartActivity(
                    Intent(context, MainActivity::class.java)
                        .putExtra(WidgetDeepLinks.EXTRA_STANDINGS_LEAGUE, league.id),
                ),
            ),
    ) {
        Column(modifier = GlanceModifier.fillMaxSize()) {
            StandingsHeader(league)
            Spacer(GlanceModifier.height(6.dp))
            if (table.isEmpty()) {
                Text(
                    text = "Open the app to load the table.",
                    style = TextStyle(color = ColorProvider(WidgetTextSecondary), fontSize = 10.sp),
                )
            } else {
                val window = if (tall) 10 else 5
                val favIdx = table.indexOfFirst { it.team.id == state.favoriteTeamId }
                    .takeIf { it >= 0 }
                val start = favIdx
                    ?.let { (it - window / 2).coerceIn(0, maxOf(0, table.size - window)) }
                    ?: 0
                val live = state.liveMatchesByLeague[league.id].orEmpty()
                val projected = projectedRanks(table, live)
                table.drop(start).take(window).forEach { entry ->
                    StandingsRow(state, entry, projected[entry.team.id])
                }
            }
        }
    }
}

/** 18dp utility bar: NL monogram, league label, ‹ › cycle buttons, ↻ refresh. */
@Composable
private fun StandingsHeader(league: League) {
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
        Spacer(GlanceModifier.width(6.dp))
        Text(
            text = league.label.uppercase(java.util.Locale.ENGLISH),
            style = TextStyle(
                color = ColorProvider(WidgetTextPrimary),
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
            ),
            modifier = GlanceModifier.defaultWeight(),
            maxLines = 1,
        )
        Box(
            modifier = GlanceModifier
                .size(18.dp)
                .clickable(
                    actionRunCallback<CycleStandingsLeagueAction>(
                        actionParametersOf(PIX_CYCLE_DIRECTION to -1),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "‹",
                style = TextStyle(color = ColorProvider(WidgetTextSecondary), fontSize = 12.sp),
            )
        }
        Box(
            modifier = GlanceModifier
                .size(18.dp)
                .clickable(
                    actionRunCallback<CycleStandingsLeagueAction>(
                        actionParametersOf(PIX_CYCLE_DIRECTION to 1),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "›",
                style = TextStyle(color = ColorProvider(WidgetTextSecondary), fontSize = 12.sp),
            )
        }
        Box(
            modifier = GlanceModifier
                .size(18.dp)
                .clickable(actionRunCallback<WidgetRefreshAction>()),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "↻",
                style = TextStyle(color = ColorProvider(WidgetTextSecondary), fontSize = 11.sp),
            )
        }
    }
}

/**
 * Strict-aligned 18dp table row:
 * [zone 2.5dp] [rank 16dp] [crest 14dp] [code 34dp] [gap] [delta] [MP 22dp] [GD 26dp] [PTS 26dp].
 */
@Composable
private fun StandingsRow(state: StandingsWidgetState, entry: StandingsEntry, projectedRank: Int?) {
    val isFav = entry.team.id == state.favoriteTeamId
    val code = entry.team.abbreviation.ifBlank { entry.team.name.take(3).uppercase(java.util.Locale.ENGLISH) }
    // Positive delta = the live projection climbs the table (improving).
    val delta = projectedRank?.let { entry.rank - it }
    Row(
        modifier = GlanceModifier.fillMaxWidth().height(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = GlanceModifier
                .width(2.5.dp)
                .height(14.dp)
                .background(ColorProvider(zoneColor(entry)))
                .cornerRadius(1.dp),
        ) {}
        Spacer(GlanceModifier.width(5.dp))
        Text(
            text = entry.rank.toString(),
            style = TextStyle(
                color = ColorProvider(if (isFav) WidgetAccent else WidgetTextSecondary),
                fontWeight = if (isFav) FontWeight.Bold else FontWeight.Normal,
                fontSize = 10.sp,
            ),
            modifier = GlanceModifier.width(16.dp),
            maxLines = 1,
        )
        Spacer(GlanceModifier.width(3.dp))
        WidgetBadge(entry.team.id, entry.team.name, code, 14.dp)
        Spacer(GlanceModifier.width(4.dp))
        Text(
            text = code,
            style = TextStyle(
                color = ColorProvider(if (isFav) WidgetAccent else WidgetTextPrimary),
                fontWeight = if (isFav) FontWeight.Bold else FontWeight.Normal,
                fontSize = 10.sp,
            ),
            modifier = GlanceModifier.width(34.dp),
            maxLines = 1,
        )
        Spacer(GlanceModifier.defaultWeight())
        when {
            delta == null || delta == 0 -> Spacer(GlanceModifier.width(10.dp))
            delta > 0 -> Text(
                text = "▲",
                style = TextStyle(color = ColorProvider(WidgetAccent), fontSize = 8.sp),
            )
            else -> Text(
                text = "▼",
                style = TextStyle(color = ColorProvider(WidgetLive), fontSize = 8.sp),
            )
        }
        Spacer(GlanceModifier.width(4.dp))
        Text(
            text = entry.played.toString(),
            style = TextStyle(
                color = ColorProvider(WidgetTextSecondary),
                fontSize = 9.sp,
                textAlign = TextAlign.End,
            ),
            modifier = GlanceModifier.width(22.dp),
            maxLines = 1,
        )
        Spacer(GlanceModifier.width(4.dp))
        Text(
            text = gdLabel(entry.goalDifference),
            style = TextStyle(
                color = ColorProvider(WidgetTextSecondary),
                fontSize = 9.sp,
                textAlign = TextAlign.End,
            ),
            modifier = GlanceModifier.width(26.dp),
            maxLines = 1,
        )
        Spacer(GlanceModifier.width(4.dp))
        Text(
            text = entry.points.toString(),
            style = TextStyle(
                color = ColorProvider(if (isFav) WidgetAccent else WidgetTextPrimary),
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                textAlign = TextAlign.End,
            ),
            modifier = GlanceModifier.width(26.dp),
            maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------------------
// Actions
// ---------------------------------------------------------------------------

/** Cycles the widget's league selection through the followed leagues. */
class CycleStandingsLeagueAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val direction = parameters[PIX_CYCLE_DIRECTION] ?: 1
        val state = runCatching { StandingsWidgetState.load(context) }.getOrNull() ?: return
        if (state.leagues.isEmpty()) return
        val prefs = runCatching {
            getAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId)
        }.getOrNull()
        val current = prefs?.get(PREF_STANDINGS_LEAGUE) ?: state.defaultLeagueId
        val idx = state.leagues.indexOfFirst { it.id == current }.let { if (it < 0) 0 else it }
        val next = state.leagues[(idx + direction).mod(state.leagues.size)]
        updateAppWidgetState(context, glanceId) { p -> p[PREF_STANDINGS_LEAGUE] = next.id }
        NextLagaStandingsWidget().update(context, glanceId)
    }
}
