package id.nextlaga.app.widget

import android.provider.AlarmClock
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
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
import id.nextlaga.app.R
import id.nextlaga.app.di.ServiceLocator
import id.nextlaga.app.domain.model.ClubBadges
import id.nextlaga.app.domain.model.Leagues
import id.nextlaga.app.domain.model.Match
import id.nextlaga.app.domain.model.MatchStatus
import id.nextlaga.app.domain.model.StandingsEntry
import id.nextlaga.app.domain.model.toDomain
import id.nextlaga.app.domain.time.WibClock
import id.nextlaga.app.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

// Widget palette matching the app's "Quiet Modern" theme: deep charcoal OLED
// surface, chalk text, single NextLaga green accent, live red, warning amber.
internal val WidgetBg = Color(0xFF0E1013)
internal val WidgetHeroBg = Color(0xFF15191E)
internal val WidgetTextPrimary = Color(0xFFF5F8FD)
internal val WidgetTextSecondary = Color(0xFF98A2A6)
internal val WidgetTimestamp = Color(0xFF6E7781)
internal val WidgetDivider = Color(0xFF1F242B)
internal val WidgetAccent = Color(0xFF00CD5F)
internal val WidgetOnAccent = Color(0xFF0E1013)
internal val WidgetLive = Color(0xFFFF5C6E)
internal val WidgetLiveContainer = Color(0xFF331622)
internal val WidgetWarning = Color(0xFFFFC65C)
internal val WidgetBadgeBg = Color(0xFF1B2127)

// ---------------------------------------------------------------------------
// Widget state (PreferencesGlanceStateDefinition) + deep-link extras
// ---------------------------------------------------------------------------

/** Widget view-mode tab, persisted per widget instance. */
enum class WidgetTab { TODAY, UPCOMING, FORM }

private val PREF_WIDGET_TAB = stringPreferencesKey("view_tab")

/** Extras MainActivity consumes for widget deep links (poster sheet, table tab). */
object WidgetDeepLinks {
    const val EXTRA_OPEN_POSTER = "nextlaga.extra.OPEN_POSTER"
    const val EXTRA_POSTER_EVENT_ID = "nextlaga.extra.POSTER_EVENT_ID"
    const val EXTRA_STANDINGS_LEAGUE = "nextlaga.extra.STANDINGS_LEAGUE"
}

/** ActionParameters keys for the widget actions. */
private val PIX_TAB = ActionParameters.Key<String>("tab")
internal val PIX_ALARM_HOUR = ActionParameters.Key<Int>("alarm_hour")
internal val PIX_ALARM_MINUTE = ActionParameters.Key<Int>("alarm_minute")
internal val PIX_ALARM_MESSAGE = ActionParameters.Key<String>("alarm_message")
private val PIX_POSTER_EVENT_ID = ActionParameters.Key<String>("poster_event_id")

// ---------------------------------------------------------------------------
// WidgetData snapshot
// ---------------------------------------------------------------------------

/** Everything the widget renders, computed from the local caches. */
data class WidgetData(
    val favoriteTeamId: String,
    val favoriteName: String,
    val nextMatch: Match?,
    val todayMatches: List<Match>,
    val liveMatches: List<Match>,
    val positionEntry: StandingsEntry?,
    val tableSize: Int,
    val lastUpdatedMillis: Long,
    val liveScoresUnavailable: Boolean,
    /** "MD 17/38" for the favorite club's league, or null. */
    val matchdayShort: String? = null,
    /** One-line goal/red-card micro timeline of the active/finished match. */
    val microTimeline: String? = null,
    /** True when anti-spoiler mode masks the next match's score. */
    val nextMatchMasked: Boolean = false,
    /** Team ids of the favorite's table rivals (Rival Radar). */
    val rivalTeamIds: Set<String> = emptySet(),
    /** True when anti-spoiler mode is on (per-match window checked per row). */
    val spoilerFreeMode: Boolean = false,
    val revealedEventIds: Set<String> = emptySet(),
    /** Favorite club's next 5 fixtures across all competitions (UPCOMING tab). */
    val favoriteUpcoming: List<Match> = emptyList(),
    /** Favorite club's last 5 completed results (FORM tab). */
    val favoriteRecent: List<Match> = emptyList(),
)

object WidgetDataProvider {
    suspend fun load(context: Context): WidgetData {
        // Idempotent - safe when the widget process boots before the app UI.
        ServiceLocator.init(context)
        val useCases = ServiceLocator.useCases
        val settings = ServiceLocator.settingsRepository

        val favorite = useCases.favorite()
        val today = useCases.today()
        val standings = useCases.standings()
        val lastUpdated = maxOf(
            settings.lastUpdatedMillis.first(),
            today.fetchedAtMillis ?: 0L,
        )

        // Fetch crests for clubs without a bundled badge (e.g. Ipswich Town)
        // from the proxy's ESPN crest cache, so WidgetBadge can render them.
        prefetchEspnBadges(
            context,
            buildList {
                favorite.nextMatch?.let {
                    add(it.homeTeam.id to it.homeTeam.name)
                    add(it.awayTeam.id to it.awayTeam.name)
                }
                today.matches.forEach {
                    add(it.homeTeam.id to it.homeTeam.name)
                    add(it.awayTeam.id to it.awayTeam.name)
                }
                standings.favoriteEntry?.let { add(it.team.id to it.team.name) }
            },
        )

        val league = Leagues.byId(settings.favoriteTeamLeagueId.first())
        val matchdayShort = standings.favoriteEntry?.let {
            "MD ${(it.played + 1).coerceIn(1, league.totalRounds ?: 38)}/${league.totalRounds ?: 38}"
        }

        // Anti-spoiler + Rival Radar state for the widget.
        val spoilerFree = settings.spoilerFreeMode.first()
        val revealed = settings.revealedEventIds.first()
        val nextMasked = nextMatchMasked(
            favorite.nextMatch, spoilerFree, revealed,
        )

        // Rival Radar: clubs within ±3 points or ±2 positions of the favorite.
        val rivalIds = buildSet {
            val fav = standings.favoriteEntry
            val table = ServiceLocator.repository.cachedStandings(league.id)?.rows.orEmpty()
                .mapNotNull { it.toDomain() }
            val favRow = table.firstOrNull { it.team.id == favorite.teamId }
            if (favRow != null) {
                table.forEach { row ->
                    if (row.team.id != favRow.team.id &&
                        (kotlin.math.abs(row.points - favRow.points) <= 3 ||
                            kotlin.math.abs(row.rank - favRow.rank) <= 2)
                    ) add(row.team.id)
                }
            }
        }

        // Micro timeline (key events) of the active/finished favorite match,
        // prefetched into the cache by MatchRefreshWorker.
        val micro = favorite.nextMatch
            ?.takeIf { it.isLive || it.isFinished }
            ?.let { m ->
                ServiceLocator.repository.cachedSummary(m.gameId.removePrefix("espn-"))
                    ?.summary?.toDomain()
                    ?.microTimeline(m.homeTeam.id, m.awayTeam.id)
            }

        // UPCOMING / FORM tabs: favorite fixtures across all competitions,
        // merged from the favorite-schedule, cross-competition and today caches.
        val now = WibClock.now()
        val favCache = ServiceLocator.repository.cachedFavoriteMatches()
            ?.matches.orEmpty().mapNotNull { it.toDomain() }
        val teamFullCache = ServiceLocator.repository.cachedTeamFull(favorite.teamId)
            ?.matches.orEmpty().mapNotNull { it.toDomain() }
        val multiCache = ServiceLocator.repository.cachedMultiToday()
            ?.matches.orEmpty().mapNotNull { it.toDomain() }
        val favoriteUpcoming = (favCache + teamFullCache + multiCache)
            .filter {
                it.involves(favorite.teamId) && !it.isFinished &&
                    it.kickoffUtc != null && it.kickoffUtc!! > now
            }
            .distinctBy { it.gameId }
            .sortedBy { it.kickoffUtc }
            .take(5)
        val favoriteRecent = (favCache + teamFullCache)
            .filter { it.involves(favorite.teamId) && it.isFinished && it.kickoffUtc != null }
            .distinctBy { it.gameId }
            .sortedByDescending { it.kickoffUtc }
            .take(5)

        return WidgetData(
            favoriteTeamId = favorite.teamId,
            favoriteName = favorite.teamName,
            nextMatch = favorite.nextMatch,
            todayMatches = today.matches,
            liveMatches = today.matches.filter { it.isLive },
            positionEntry = standings.favoriteEntry,
            tableSize = standings.fullTable.size,
            lastUpdatedMillis = lastUpdated,
            liveScoresUnavailable = favorite.liveScoresUnavailable || today.liveScoresUnavailable,
            matchdayShort = matchdayShort,
            microTimeline = micro,
            nextMatchMasked = nextMasked,
            rivalTeamIds = rivalIds,
            spoilerFreeMode = spoilerFree,
            revealedEventIds = revealed,
            favoriteUpcoming = favoriteUpcoming,
            favoriteRecent = favoriteRecent,
        )
    }

    /** Anti-spoiler window check: kickoff 00:00-06:30 WIB, live or <12 h past. */
    internal fun nextMatchMasked(match: Match?, spoilerFree: Boolean, revealed: Set<String>): Boolean {
        if (match == null || !spoilerFree || match.gameId in revealed) return false
        val kickoff = match.kickoffUtc ?: return false
        val wibTime = java.time.LocalTime.ofInstant(kickoff, WibClock.ZONE)
        if (wibTime < java.time.LocalTime.MIDNIGHT || wibTime > java.time.LocalTime.of(6, 30)) return false
        return when {
            match.isLive -> true
            match.isFinished -> {
                val hoursSince = java.time.Duration.between(kickoff, WibClock.now()).toHours()
                hoursSince in 0..12
            }
            else -> false
        }
    }

    /** True when the kickoff sits in the late-night WIB window (00:00-06:30). */
    internal fun isLateNightKickoff(kickoff: Instant): Boolean {
        val wibTime = java.time.LocalTime.ofInstant(kickoff, WibClock.ZONE)
        return wibTime >= java.time.LocalTime.MIDNIGHT && wibTime <= java.time.LocalTime.of(6, 30)
    }

    /** Per-row spoiler check for today's fixture lines. */
    fun isRowMasked(data: WidgetData, match: Match): Boolean =
        nextMatchMasked(match, data.spoilerFreeMode, data.revealedEventIds)

    private fun empty() = WidgetData(
        favoriteTeamId = "",
        favoriteName = "",
        nextMatch = null,
        todayMatches = emptyList(),
        liveMatches = emptyList(),
        positionEntry = null,
        tableSize = 20,
        lastUpdatedMillis = 0L,
        liveScoresUnavailable = false,
    )

    /**
     * Downloads missing club crests from the proxy's ESPN crest cache into
     * filesDir/espn_badges/<id>.png (once per club, then served from disk).
     * Network failures are silently ignored - the abbreviation-circle
     * fallback covers any crest that never arrives.
     */
    internal suspend fun prefetchEspnBadges(
        context: Context,
        teams: List<Pair<String, String>>,
    ) = withContext(Dispatchers.IO) {
        val dir = java.io.File(context.filesDir, "espn_badges")
        if (!dir.exists()) dir.mkdirs()
        teams.distinctBy { it.first }
            .filter { (id, name) ->
                ClubBadges.badgeFor(id, name) == null && ClubBadges.espnCrestUrl(id) != null
            }
            .mapNotNull { (id, _) ->
                val file = java.io.File(dir, "$id.png")
                if (file.exists() && file.length() > 1_000L) null else file to ClubBadges.espnCrestUrl(id)
            }
            .forEach { (file, url) ->
                runCatching {
                    val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                    conn.connectTimeout = 5_000
                    conn.readTimeout = 5_000
                    conn.inputStream.use { input ->
                        file.outputStream().use { output -> input.copyTo(output) }
                    }
                    if (file.length() < 1_000L) file.delete()
                }
            }
    }
}

// ---------------------------------------------------------------------------
// Widget + receiver + actions
// ---------------------------------------------------------------------------

/**
 * NextLaga primary home-screen widget - compact bento layout with a hero
 * next-match card, view-mode tabs (TODAY / UPCOMING / FORM) and zero-height
 * Rival Radar accents. Three responsive tiers:
 *  - SHORT (4x2): micro header + one-line hero + today's fixture rows.
 *  - MEDIUM (4x3): + tabs, full hero (codes under crests), micro timeline.
 *  - TALL (4x4+): more fixture rows.
 */
class NextLagaWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(
        setOf(
            DpSize(250.dp, 110.dp), // 4x2 compact
            DpSize(320.dp, 210.dp), // 4x3 medium
            DpSize(320.dp, 280.dp), // 4x4+ tall
        ),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = WidgetDataProvider.load(context)
        val prefs = runCatching {
            getAppWidgetState(context, PreferencesGlanceStateDefinition, id)
        }.getOrNull()
        val savedTab = prefs?.get(PREF_WIDGET_TAB)
        provideContent {
            GlanceTheme {
                val size = LocalSize.current
                val tab = savedTab?.let { t -> runCatching { WidgetTab.valueOf(t) }.getOrNull() }
                    ?: WidgetTab.TODAY
                val tier = when {
                    size.height < 180.dp -> WidgetTier.SHORT
                    size.height < 260.dp -> WidgetTier.MEDIUM
                    else -> WidgetTier.TALL
                }
                WidgetRoot(data, tier, size.height.value, tab)
            }
        }
    }
}

class NextLagaWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = NextLagaWidget()
}

/** Tapping the ↻ icon enqueues a network-constrained one-time refresh. */
class WidgetRefreshAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        id.nextlaga.app.worker.MatchRefreshWorker.enqueueOneTime(context)
    }
}

/** Switches the widget's view-mode tab (persisted per widget instance). */
class SwitchWidgetTabAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val tab = parameters[PIX_TAB] ?: return
        updateAppWidgetState(context, glanceId) { prefs -> prefs[PREF_WIDGET_TAB] = tab }
        NextLagaWidget().update(context, glanceId)
    }
}

/**
 * 1-tap late-night kickoff alarm: sets the system alarm clock for 10 minutes
 * before the WIB kickoff via AlarmClock.ACTION_SET_ALARM.
 */
class SetKickoffAlarmAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val hour = parameters[PIX_ALARM_HOUR] ?: return
        val minute = parameters[PIX_ALARM_MINUTE] ?: return
        val message = parameters[PIX_ALARM_MESSAGE] ?: "NextLaga"
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, message)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }
}

/** Opens MainActivity which launches the MatchdayPosterSheet for the event. */
class OpenPosterAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val eventId = parameters[PIX_POSTER_EVENT_ID] ?: return
        val intent = Intent(context, MainActivity::class.java).apply {
            putExtra(WidgetDeepLinks.EXTRA_OPEN_POSTER, true)
            putExtra(WidgetDeepLinks.EXTRA_POSTER_EVENT_ID, eventId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }
}

private enum class WidgetTier { SHORT, MEDIUM, TALL }

// ---------------------------------------------------------------------------
// Rendering
// ---------------------------------------------------------------------------

private val headerStyle = TextStyle(
    color = ColorProvider(WidgetAccent),
    fontWeight = FontWeight.Bold,
    fontSize = 11.sp,
)

private val titleStyle = TextStyle(
    color = ColorProvider(WidgetTextPrimary),
    fontWeight = FontWeight.Bold,
    fontSize = 11.sp,
)

private val secondaryStyle = TextStyle(
    color = ColorProvider(WidgetTextSecondary),
    fontSize = 10.sp,
)

/** Club crest: bundled badge → proxy-cached ESPN crest → abbreviation circle. */
@Composable
internal fun WidgetBadge(teamId: String, teamName: String, abbreviation: String, size: Dp) {
    val resId = ClubBadges.badgeFor(teamId, teamName)
    val espnBitmap = if (resId == null) cachedEspnBadgeBitmap(LocalContext.current, teamId) else null
    when {
        resId != null -> Image(
            provider = ImageProvider(resId),
            contentDescription = null,
            modifier = GlanceModifier.size(size),
        )
        espnBitmap != null -> Image(
            provider = ImageProvider(espnBitmap),
            contentDescription = null,
            modifier = GlanceModifier.size(size),
        )
        else -> {
            Box(
                modifier = GlanceModifier
                    .size(size)
                    .background(ColorProvider(WidgetBadgeBg))
                    .cornerRadius(size / 2f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = abbreviation.ifBlank { teamName.take(3).uppercase(java.util.Locale.ENGLISH) },
                    style = TextStyle(color = ColorProvider(WidgetTextSecondary), fontSize = 8.sp),
                )
            }
        }
    }
}

/** Decodes a proxy-cached ESPN crest previously stored by prefetchEspnBadges. */
internal fun cachedEspnBadgeBitmap(context: Context, teamId: String): Bitmap? {
    if (!teamId.matches(Regex("\\d+"))) return null
    val file = java.io.File(java.io.File(context.filesDir, "espn_badges"), "$teamId.png")
    if (!file.exists() || file.length() < 1_000L) return null
    return BitmapFactory.decodeFile(file.absolutePath)
}

@Composable
private fun WidgetRoot(data: WidgetData, tier: WidgetTier, heightDp: Float, tab: WidgetTab) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ColorProvider(WidgetBg))
            .cornerRadius(20.dp)
            // Tap anywhere to open the app; ↻ / tabs / hero actions keep their
            // own actions (child clickables take precedence in Glance).
            .clickable(actionStartActivity(Intent(LocalContext.current, MainActivity::class.java)))
            .padding(horizontal = 10.dp, vertical = 9.dp),
    ) {
        if (data.lastUpdatedMillis == 0L) {
            MicroHeader(data)
            Spacer(GlanceModifier.height(8.dp))
            Text(
                text = "Loading match data — open the app to fetch the latest fixtures, live scores and tables.",
                style = secondaryStyle,
            )
            return@Column
        }
        MicroHeader(data)
        Spacer(GlanceModifier.height(6.dp))
        HeroBentoCard(data, tier)
        Spacer(GlanceModifier.height(6.dp))
        if (tier == WidgetTier.SHORT) {
            // A 4×2 has no room for the tab pill — always today's fixtures.
            FixtureList(data, tab = WidgetTab.TODAY, maxRows = budgetRows(heightDp, tier, false))
        } else {
            TabPill(tab)
            Spacer(GlanceModifier.height(6.dp))
            val rows = budgetRows(heightDp, tier, !data.nextMatchMasked && !data.microTimeline.isNullOrBlank())
            when (tab) {
                WidgetTab.TODAY -> FixtureList(data, tab, rows)
                WidgetTab.UPCOMING -> FixtureList(data, tab, minOf(rows, 5))
                WidgetTab.FORM -> FormList(data, minOf(rows, 5))
            }
        }
    }
}

/** The 18dp utility bar: NL monogram, timestamp, standing chip, LIVE, ↻. */
@Composable
private fun MicroHeader(data: WidgetData) {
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
                style = TextStyle(color = ColorProvider(WidgetOnAccent), fontWeight = FontWeight.Bold, fontSize = 9.sp),
            )
        }
        Spacer(GlanceModifier.width(5.dp))
        Text(
            text = microStamp(data.lastUpdatedMillis),
            style = TextStyle(color = ColorProvider(WidgetTimestamp), fontWeight = FontWeight.Medium, fontSize = 9.sp),
            modifier = GlanceModifier.defaultWeight(),
            maxLines = 1,
        )
        data.positionEntry?.let { entry ->
            Text(
                text = "#${entry.rank} · ${entry.points}P",
                style = TextStyle(color = ColorProvider(WidgetTextSecondary), fontSize = 10.sp),
            )
            Spacer(GlanceModifier.width(6.dp))
        }
        if (data.liveMatches.isNotEmpty()) {
            LiveDot()
            Spacer(GlanceModifier.width(6.dp))
        }
        Box(
            modifier = GlanceModifier
                .size(18.dp)
                .clickable(actionRunCallback<WidgetRefreshAction>()),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "↻",
                style = TextStyle(color = ColorProvider(WidgetTextSecondary), fontSize = 12.sp),
            )
        }
    }
}

/** Compact red LIVE dot+badge for the micro header. */
@Composable
private fun LiveDot() {
    Row(
        modifier = GlanceModifier
            .background(ColorProvider(WidgetLiveContainer))
            .cornerRadius(7.dp)
            .padding(horizontal = 5.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = GlanceModifier
                .size(5.dp)
                .background(ColorProvider(WidgetLive))
                .cornerRadius(2.5.dp),
        ) {}
        Spacer(GlanceModifier.width(3.dp))
        Text(
            text = "LIVE",
            style = TextStyle(color = ColorProvider(WidgetLive), fontSize = 9.sp, fontWeight = FontWeight.Bold),
        )
    }
}

/**
 * The symmetrical hero bento card: home — center status — away, with the
 * late-night alarm + poster quick actions overlaid in the top-right corner.
 */
@Composable
private fun HeroBentoCard(data: WidgetData, tier: WidgetTier) {
    val next = data.nextMatch
    val heroPad = if (tier == WidgetTier.SHORT) 8.dp else 10.dp
    val crest = if (tier == WidgetTier.SHORT) 22.dp else 26.dp
    Box(
        modifier = GlanceModifier
            .fillMaxWidth()
            .background(ColorProvider(WidgetHeroBg))
            .cornerRadius(12.dp),
    ) {
        Column(
            modifier = GlanceModifier.fillMaxWidth().padding(heroPad),
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (next == null) {
                    Text(
                        text = "No upcoming match found for this season.",
                        style = secondaryStyle,
                        modifier = GlanceModifier.defaultWeight(),
                    )
                } else {
                    HeroTeam(next.homeTeam, data.favoriteTeamId, crest)
                    Spacer(GlanceModifier.defaultWeight())
                    HeroCenter(data, next)
                    Spacer(GlanceModifier.defaultWeight())
                    HeroTeam(next.awayTeam, data.favoriteTeamId, crest)
                }
            }
            // Integrated micro timeline (MEDIUM & TALL, unmasked).
            if (tier != WidgetTier.SHORT && !data.nextMatchMasked && !data.microTimeline.isNullOrBlank()) {
                Spacer(GlanceModifier.height(6.dp))
                Box(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(ColorProvider(WidgetDivider)),
                ) {}
                Spacer(GlanceModifier.height(4.dp))
                Text(
                    text = data.microTimeline!!,
                    style = TextStyle(color = ColorProvider(WidgetAccent), fontSize = 9.5.sp),
                    maxLines = 1,
                )
            }
        }
        // Quick actions overlaid in the hero's top-right corner.
        if (next != null) {
            Box(
                modifier = GlanceModifier.fillMaxWidth(),
                contentAlignment = Alignment.TopEnd,
            ) {
                Row(
                    modifier = GlanceModifier.padding(horizontal = 3.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                val kickoff = next.kickoffUtc
                if (next.status == MatchStatus.SCHEDULED && kickoff != null &&
                    WidgetDataProvider.isLateNightKickoff(kickoff)
                ) {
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
                    Spacer(GlanceModifier.width(2.dp))
                }
                val eventId = next.gameId.removePrefix("espn-")
                if (eventId.all { it.isDigit() }) {
                    HeroIconButton(
                        glyph = "↗",
                        action = actionRunCallback<OpenPosterAction>(
                            actionParametersOf(PIX_POSTER_EVENT_ID to eventId),
                        ),
                    )
                }
                }
            }
        }
    }
}

/** Subtle 18dp hero quick-action button (alarm / poster). */
@Composable
internal fun HeroIconButton(glyph: String, action: androidx.glance.action.Action) {
    Box(
        modifier = GlanceModifier
            .size(18.dp)
            .clickable(action),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = glyph,
            style = TextStyle(color = ColorProvider(WidgetTextSecondary), fontSize = 11.sp),
        )
    }
}

/** One hero column: crest over the 3-letter code. */
@Composable
internal fun HeroTeam(
    team: id.nextlaga.app.domain.model.Team,
    favoriteTeamId: String,
    crest: Dp,
    modifier: GlanceModifier = GlanceModifier,
) {
    val isFav = team.id == favoriteTeamId
    val code = team.abbreviation.ifBlank { team.name.take(3).uppercase(java.util.Locale.ENGLISH) }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        WidgetBadge(
            teamId = team.id,
            teamName = team.name,
            abbreviation = code,
            size = crest,
        )
        Spacer(GlanceModifier.height(2.dp))
        Text(
            text = code,
            style = TextStyle(
                color = ColorProvider(if (isFav) WidgetAccent else WidgetTextPrimary),
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
            ),
        )
    }
}

/** Hero center: kickoff/countdown (pre), score + status (live/post), masked. */
@Composable
private fun HeroCenter(data: WidgetData, next: Match, modifier: GlanceModifier = GlanceModifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            data.nextMatchMasked -> Text(
                text = if (next.isFinished) "FT · TAP TO REVEAL" else "LIVE · HIDDEN",
                style = TextStyle(color = ColorProvider(WidgetWarning), fontWeight = FontWeight.Bold, fontSize = 10.sp),
                maxLines = 1,
            )
            next.status == MatchStatus.POSTPONED -> {
                Text(
                    text = "Postponed",
                    style = TextStyle(color = ColorProvider(WidgetWarning), fontWeight = FontWeight.Bold, fontSize = 10.sp),
                )
                Text(text = "TBC", style = secondaryStyle)
            }
            next.isLive && next.hasScore -> {
                Text(
                    text = "${next.homeScore} - ${next.awayScore}",
                    style = TextStyle(color = ColorProvider(WidgetTextPrimary), fontWeight = FontWeight.Bold, fontSize = 16.sp),
                )
                Text(
                    text = statusLine(next),
                    style = TextStyle(color = ColorProvider(WidgetLive), fontWeight = FontWeight.Bold, fontSize = 10.sp),
                )
            }
            next.isFinished && next.hasScore -> {
                Text(
                    text = "${next.homeScore} - ${next.awayScore}",
                    style = TextStyle(color = ColorProvider(WidgetTextPrimary), fontWeight = FontWeight.Bold, fontSize = 16.sp),
                )
                Text(
                    text = "FT",
                    style = TextStyle(color = ColorProvider(WidgetTextSecondary), fontWeight = FontWeight.Bold, fontSize = 10.sp),
                )
            }
            next.isLive -> Text(
                text = statusLine(next),
                style = TextStyle(color = ColorProvider(WidgetLive), fontWeight = FontWeight.Bold, fontSize = 10.sp),
            )
            next.kickoffUtc != null -> {
                Text(
                    text = DateTimeFormatter
                        .ofPattern("HH:mm 'WIB'", Locale.ENGLISH)
                        .withZone(WibClock.ZONE)
                        .format(next.kickoffUtc),
                    style = TextStyle(color = ColorProvider(WidgetTextPrimary), fontWeight = FontWeight.Bold, fontSize = 13.sp),
                )
                val dateLine = wibDateLine(next.kickoffUtc!!)
                val countdown = indonesianCountdown(next.kickoffUtc!!)
                Text(
                    text = if (countdown != null) "$dateLine · $countdown" else dateLine,
                    style = TextStyle(color = ColorProvider(WidgetAccent), fontSize = 9.5.sp),
                    maxLines = 1,
                )
            }
            else -> Text(text = "TBC", style = secondaryStyle)
        }
    }
}

/** Segmented view-mode pill: TODAY | UPCOMING | FORM. */
@Composable
private fun TabPill(current: WidgetTab) {
    Row(modifier = GlanceModifier.fillMaxWidth()) {
        WidgetTab.entries.forEachIndexed { index, tab ->
            val selected = tab == current
            Box(
                modifier = GlanceModifier
                    .defaultWeight()
                    .background(ColorProvider(if (selected) WidgetHeroBg else Color.Transparent))
                    .cornerRadius(8.dp)
                    .clickable(
                        actionRunCallback<SwitchWidgetTabAction>(
                            actionParametersOf(PIX_TAB to tab.name),
                        ),
                    )
                    .padding(vertical = 3.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = when (tab) {
                        WidgetTab.TODAY -> "TODAY"
                        WidgetTab.UPCOMING -> "UPCOMING"
                        WidgetTab.FORM -> "FORM"
                    },
                    style = TextStyle(
                        color = ColorProvider(if (selected) WidgetAccent else WidgetTextSecondary),
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 9.sp,
                    ),
                )
            }
            if (index < WidgetTab.entries.lastIndex) Spacer(GlanceModifier.width(4.dp))
        }
    }
}

/**
 * How many compact fixture rows fit below the micro header + hero card
 * (+ tab pill + micro timeline) for the given widget height and tier.
 * Rows are never silently clipped — overflow is summarized by a
 * "+N more matches" line instead.
 */
private fun budgetRows(heightDp: Float, tier: WidgetTier, timeline: Boolean): Int {
    val reserved = when {
        tier == WidgetTier.SHORT -> 70f
        timeline -> 152f
        else -> 138f
    }
    return (((heightDp - reserved) / 18f).toInt()).coerceIn(1, 15)
}

/** Fixture rows for the TODAY / UPCOMING tabs with a concise footer. */
@Composable
private fun FixtureList(data: WidgetData, tab: WidgetTab, maxRows: Int) {
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        val matches = when (tab) {
            WidgetTab.TODAY -> data.todayMatches
            WidgetTab.UPCOMING -> data.favoriteUpcoming
            else -> data.favoriteUpcoming
        }
        if (matches.isEmpty()) {
            Text(
                text = when (tab) {
                    WidgetTab.UPCOMING -> "No upcoming fixtures for your club."
                    else -> "No fixtures today."
                },
                style = secondaryStyle,
            )
        } else {
            matches.take(maxRows).forEach { match ->
                FixtureRow(data, tab, match)
                Spacer(GlanceModifier.height(2.dp))
            }
            val remaining = matches.size - maxRows
            if (remaining > 0) {
                Text(
                    text = "+$remaining more matches",
                    style = TextStyle(
                        color = ColorProvider(WidgetTimestamp),
                        fontSize = 9.5.sp,
                        textAlign = androidx.glance.text.TextAlign.Center,
                    ),
                    modifier = GlanceModifier.fillMaxWidth(),
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Strict-aligned 18dp fixture row:
 * [accent 2.5dp] [home 34dp] [crest 15dp] [center 54dp] [crest 15dp] [away + RIVAL tag].
 */
@Composable
private fun FixtureRow(data: WidgetData, tab: WidgetTab, match: Match) {
    val kickoff = match.kickoffUtc
    val favorite = match.involves(data.favoriteTeamId)
    val isRival = !favorite &&
        (match.homeTeam.id in data.rivalTeamIds || match.awayTeam.id in data.rivalTeamIds)
    val masked = WidgetDataProvider.isRowMasked(data, match)
    val home = match.homeTeam.abbreviation.ifBlank { match.homeTeam.name.take(3).uppercase(java.util.Locale.ENGLISH) }
    val away = match.awayTeam.abbreviation.ifBlank { match.awayTeam.name.take(3).uppercase(java.util.Locale.ENGLISH) }
    Row(
        modifier = GlanceModifier.fillMaxWidth().height(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Zero-height rival radar accent on the far-left edge.
        Box(
            modifier = GlanceModifier
                .width(2.5.dp)
                .height(14.dp)
                .background(ColorProvider(if (isRival) WidgetLive else Color.Transparent))
                .cornerRadius(1.dp),
        ) {}
        Spacer(GlanceModifier.width(5.dp))
        Text(
            text = home,
            style = TextStyle(
                color = ColorProvider(
                    if (match.homeTeam.id == data.favoriteTeamId) WidgetAccent else WidgetTextPrimary,
                ),
                fontSize = 10.sp,
                fontWeight = if (favorite) FontWeight.Bold else FontWeight.Normal,
                textAlign = androidx.glance.text.TextAlign.End,
            ),
            modifier = GlanceModifier.width(34.dp),
            maxLines = 1,
        )
        Spacer(GlanceModifier.width(4.dp))
        WidgetBadge(match.homeTeam.id, match.homeTeam.name, home, 15.dp)
        Spacer(GlanceModifier.width(4.dp))
        Text(
            text = when {
                masked -> "? - ?"
                match.hasScore -> "${match.homeScore} - ${match.awayScore}"
                match.isLive -> "LIVE"
                match.status == MatchStatus.POSTPONED -> "PP"
                kickoff != null -> when (tab) {
                    WidgetTab.UPCOMING -> upcomingStamp(kickoff)
                    else -> DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
                        .withZone(WibClock.ZONE)
                        .format(kickoff)
                }
                else -> "vs"
            },
            style = TextStyle(
                color = ColorProvider(if (match.isLive) WidgetLive else WidgetTextSecondary),
                fontSize = if (tab == WidgetTab.UPCOMING) 9.sp else 10.sp,
                fontWeight = if (match.isLive) FontWeight.Bold else FontWeight.Normal,
                textAlign = androidx.glance.text.TextAlign.Center,
            ),
            modifier = GlanceModifier.width(54.dp),
            maxLines = 1,
        )
        Spacer(GlanceModifier.width(4.dp))
        WidgetBadge(match.awayTeam.id, match.awayTeam.name, away, 15.dp)
        Spacer(GlanceModifier.width(4.dp))
        Row(
            modifier = GlanceModifier.defaultWeight(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = away,
                style = TextStyle(
                    color = ColorProvider(
                        if (match.awayTeam.id == data.favoriteTeamId) WidgetAccent else WidgetTextPrimary,
                    ),
                    fontSize = 10.sp,
                    fontWeight = if (favorite) FontWeight.Bold else FontWeight.Normal,
                    textAlign = androidx.glance.text.TextAlign.Start,
                ),
                maxLines = 1,
            )
            if (isRival) {
                Spacer(GlanceModifier.width(3.dp))
                Text(
                    text = "RIVAL",
                    style = TextStyle(color = ColorProvider(WidgetLive), fontSize = 8.sp),
                    maxLines = 1,
                )
            }
        }
    }
}

/** FORM tab: last-5 results as W/D/L badge + opponent + scoreline. */
@Composable
private fun FormList(data: WidgetData, maxRows: Int) {
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        if (data.favoriteRecent.isEmpty()) {
            Text(text = "No completed matches yet.", style = secondaryStyle)
        } else {
            data.favoriteRecent.take(maxRows).forEach { match ->
                FormRow(data, match)
                Spacer(GlanceModifier.height(2.dp))
            }
        }
    }
}

@Composable
private fun FormRow(data: WidgetData, match: Match) {
    val favId = data.favoriteTeamId
    val favHome = match.isHome(favId)
    val favScore = if (favHome) match.homeScore else match.awayScore
    val oppScore = if (favHome) match.awayScore else match.homeScore
    val result = when {
        favScore == null || oppScore == null -> 'D'
        favScore > oppScore -> 'W'
        favScore < oppScore -> 'L'
        else -> 'D'
    }
    val (color, badgeBg) = when (result) {
        'W' -> WidgetAccent to WidgetAccent.copy(alpha = 0.14f)
        'L' -> WidgetLive to WidgetLive.copy(alpha = 0.14f)
        else -> WidgetTextSecondary to WidgetBadgeBg
    }
    val opponent = match.opponentOf(favId)
    val oppCode = opponent.abbreviation.ifBlank { opponent.name.take(3).uppercase(java.util.Locale.ENGLISH) }
    val masked = WidgetDataProvider.isRowMasked(data, match)
    Row(
        modifier = GlanceModifier.fillMaxWidth().height(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = GlanceModifier
                .size(16.dp)
                .background(ColorProvider(badgeBg))
                .cornerRadius(4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = result.toString(),
                style = TextStyle(color = ColorProvider(color), fontWeight = FontWeight.Bold, fontSize = 9.sp),
            )
        }
        Spacer(GlanceModifier.width(6.dp))
        WidgetBadge(opponent.id, opponent.name, oppCode, 15.dp)
        Spacer(GlanceModifier.width(4.dp))
        Text(
            text = oppCode,
            style = TextStyle(color = ColorProvider(WidgetTextPrimary), fontSize = 10.sp, fontWeight = FontWeight.Bold),
            modifier = GlanceModifier.defaultWeight(),
            maxLines = 1,
        )
        Text(
            text = if (favHome) "H" else "A",
            style = TextStyle(color = ColorProvider(WidgetTimestamp), fontSize = 9.sp),
        )
        Spacer(GlanceModifier.width(6.dp))
        Text(
            text = if (masked) "? - ?" else "${favScore ?: 0} - ${oppScore ?: 0}",
            style = TextStyle(color = ColorProvider(color), fontWeight = FontWeight.Bold, fontSize = 10.sp),
            maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------

/** Plain (non-composable) status label for widget use. */
private fun statusLine(match: Match): String = when (match.status) {
    MatchStatus.HALF_TIME -> "HT"
    else -> "LIVE" + (match.clock?.let { " · $it" } ?: "")
}

/** Compact "2d 04h 31m" fragment from the countdown triple. */
private fun countdownParts(parts: Triple<Long, Long, Long>): String =
    "${parts.first}d ${parts.second.toString().padStart(2, '0')}h " +
        parts.third.toString().padStart(2, '0') + "m"

/** "2j 15m" — Indonesian-style countdown (jam/menit). */
internal fun indonesianCountdown(kickoff: Instant): String? {
    val parts = WibClock.countdownTo(kickoff) ?: return null
    val (d, h, m) = parts
    return when {
        d > 0 -> "${d}h ${h}j"
        h > 0 -> "${h}j ${m.toString().padStart(2, '0')}m"
        else -> "${m}m"
    }
}

/** "Sen, 29 Des" — Indonesian weekday + date, WIB. */
private fun wibDateLine(kickoff: Instant): String =
    DateTimeFormatter.ofPattern("E, d MMM", Locale("id"))
        .withZone(WibClock.ZONE)
        .format(kickoff)

/** "02:50 WIB" today, "28 Dec · 02:50 WIB" otherwise — the true WIB stamp. */
private fun microStamp(millis: Long): String {
    val zoned = Instant.ofEpochMilli(millis).atZone(WibClock.ZONE)
    val today = java.time.LocalDate.now(WibClock.ZONE)
    val pattern = if (zoned.toLocalDate() == today) "HH:mm" else "d MMM · HH:mm"
    return DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH).format(zoned) + " WIB"
}

/** UPCOMING-tab center stamp: "31 Des 03:00" (WIB). */
private fun upcomingStamp(kickoff: Instant): String =
    DateTimeFormatter.ofPattern("d MMM HH:mm", Locale("id"))
        .withZone(WibClock.ZONE)
        .format(kickoff)
