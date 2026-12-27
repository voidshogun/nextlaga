package id.nextlaga.app.widget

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
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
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
import androidx.glance.layout.ContentScale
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// Widget palette matching the app's "Quiet Modern" theme: deep navy OLED
// surface, chalk text, single Chelsea accent, live red and warning amber.
private val WidgetBg = Color(0xFF0E1013)
private val WidgetTextPrimary = Color(0xFFF5F8FD)
private val WidgetTextSecondary = Color(0xFF98A2A6)
private val WidgetAccent = Color(0xFF00CD5F)
private val WidgetLive = Color(0xFFFF5C6E)
private val WidgetWarning = Color(0xFFFFC65C)
private val WidgetLiveContainer = Color(0xFF331622)
private val WidgetBadgeBg = Color(0xFF1B2127)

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
)

object WidgetDataProvider {
    suspend fun load(context: Context): WidgetData {
        // Idempotent — safe when the widget process boots before the app UI.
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
        )
    }

    /** Anti-spoiler window check: kickoff 00:00–06:30 WIB, live or <12 h past. */
    private fun nextMatchMasked(match: Match?, spoilerFree: Boolean, revealed: Set<String>): Boolean {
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
     * Network failures are silently ignored — the abbreviation-circle
     * fallback covers any crest that never arrives.
     */
    private suspend fun prefetchEspnBadges(
        context: Context,
        teams: List<Pair<String, String>>,
    ) = coroutineScope {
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
                launch(Dispatchers.IO) {
                    runCatching {
                        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                        conn.connectTimeout = 5_000
                        conn.readTimeout = 5_000
                        conn.inputStream.use { input ->
                            file.outputStream().use { output -> input.copyTo(output) }
                        }
                        if (file.length() < 1_000L) file.delete()
                    }
                    if (file.exists() && file.length() < 1_000L) file.delete()
                }
            }
    }
}

/**
 * NextLaga home-screen widget (Jetpack Glance) with three responsive
 * tiers — every tier shows the favorite club's next fixture AND today's
 * fixtures, scaled to the placed size:
 *  - SHORT (4x2): one-line next match (with countdown), then compact fixture
 *    rows for the WIB day, league position inline in the header.
 *  - MEDIUM (4x3): two-line next match block + as many fixture rows as fit.
 *  - TALL (4x4+): all of today's fixtures when space allows.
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
        provideContent {
            GlanceTheme {
                val size = LocalSize.current
                val tier = when {
                    size.height < 180.dp -> WidgetTier.SHORT
                    size.height < 260.dp -> WidgetTier.MEDIUM
                    else -> WidgetTier.TALL
                }
                WidgetRoot(data, tier, size.height.value)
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

private val posStyle = TextStyle(
    color = ColorProvider(WidgetAccent),
    fontWeight = FontWeight.Bold,
    fontSize = 9.sp,
)

private val countdownStyle = TextStyle(
    color = ColorProvider(WidgetAccent),
    fontWeight = FontWeight.Bold,
    fontSize = 10.sp,
)

/** Club crest: bundled badge → proxy-cached ESPN crest → abbreviation circle. */
@Composable
private fun WidgetBadge(teamId: String, teamName: String, abbreviation: String, size: Dp) {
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
private fun cachedEspnBadgeBitmap(context: Context, teamId: String): Bitmap? {
    if (!teamId.matches(Regex("\\d+"))) return null
    val file = java.io.File(java.io.File(context.filesDir, "espn_badges"), "$teamId.png")
    if (!file.exists() || file.length() < 1_000L) return null
    return BitmapFactory.decodeFile(file.absolutePath)
}
@Composable
private fun WidgetRoot(data: WidgetData, tier: WidgetTier, heightDp: Float) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ColorProvider(WidgetBg))
            .cornerRadius(18.dp)
            // Tap anywhere to open the app; the ↻ child keeps its own
            // refresh action (child clickables take precedence in Glance).
            .clickable(actionStartActivity(Intent(LocalContext.current, MainActivity::class.java)))
            .padding(14.dp),
    ) {
        when {
            data.lastUpdatedMillis == 0L -> {
                Header(data, showPosition = false)
                Spacer(GlanceModifier.height(8.dp))
                Text(
                    text = "Loading match data… open the app to fetch the latest fixtures, live scores and tables.",
                    style = secondaryStyle,
                )
            }
            tier == WidgetTier.SHORT -> {
                Header(data, showPosition = true)
                Spacer(GlanceModifier.height(6.dp))
                NextMatchRow(data)
                Spacer(GlanceModifier.height(6.dp))
                FixtureList(data, maxRows = todayRowsFor(heightDp, tier), showLabel = false)
            }
            else -> {
                Header(data, showPosition = false)
                Spacer(GlanceModifier.height(8.dp))
                ShortBody(data)
                Spacer(GlanceModifier.height(8.dp))
                FixtureList(data, maxRows = todayRowsFor(heightDp, tier), showLabel = true)
            }
        }
    }
}

/**
 * How many compact fixture rows fit below the header + next-match block for
 * the given widget height and tier. Rows are never silently clipped —
 * overflow is summarized by a "+N more" line instead.
 */
private fun todayRowsFor(heightDp: Float, tier: WidgetTier): Int {
    // Reserved space = padding + header + next-match block (+ label on full tiers).
    val reserved = if (tier == WidgetTier.SHORT) 80f else 138f
    return ((heightDp - reserved) / 17f).toInt().coerceIn(1, 15)
}

/**
 * SHORT tier: the favorite club's next fixture as ONE row — badge, pairing
 * and the live score / countdown on the right.
 */
@Composable
private fun NextMatchRow(data: WidgetData) {
    val next = data.nextMatch
    if (next == null) {
        Text(text = "No upcoming match found for this season.", style = secondaryStyle)
        return
    }
    val homeIsFav = next.homeTeam.id == data.favoriteTeamId
    val opponent = if (homeIsFav) next.awayTeam else next.homeTeam
    val oppAbbr = opponent.abbreviation.ifBlank { opponent.name.take(3).uppercase(java.util.Locale.ENGLISH) }
    val favAbbr = data.favoriteName.take(3).uppercase(java.util.Locale.ENGLISH)
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        WidgetBadge(
            teamId = data.favoriteTeamId,
            teamName = data.favoriteName,
            abbreviation = favAbbr,
            size = 20.dp,
        )
        Spacer(GlanceModifier.width(6.dp))
        Text(
            text = (if (homeIsFav) "H · " else "A · ") + favAbbr + " vs " + oppAbbr,
            style = titleStyle,
            modifier = GlanceModifier.defaultWeight(),
        )
        when {
            next.status == MatchStatus.POSTPONED -> Text(
                text = "Postponed",
                style = TextStyle(color = ColorProvider(WidgetWarning), fontSize = 10.sp),
            )
            data.nextMatchMasked -> Text(
                text = if (next.isFinished) "FT · TAP TO REVEAL" else "LIVE · SCORE HIDDEN",
                style = TextStyle(color = ColorProvider(WidgetTextSecondary), fontWeight = FontWeight.Bold, fontSize = 10.sp),
            )
            next.isLive -> if (next.hasScore) {
                Text(
                    text = "${next.homeScore} – ${next.awayScore}",
                    style = TextStyle(color = ColorProvider(WidgetLive), fontWeight = FontWeight.Bold, fontSize = 11.sp),
                )
            } else {
                Text(text = statusLine(next), style = TextStyle(color = ColorProvider(WidgetLive), fontWeight = FontWeight.Bold, fontSize = 10.sp))
            }
            next.kickoffUtc != null -> {
                val countdown = WibClock.countdownTo(next.kickoffUtc!!, WibClock.now())
                if (countdown != null && next.status == MatchStatus.SCHEDULED) {
                    Text(text = "In " + countdownParts(countdown), style = countdownStyle)
                } else {
                    Text(
                        text = java.time.format.DateTimeFormatter
                            .ofPattern("EEE d MMM · HH:mm", java.util.Locale.ENGLISH)
                            .withZone(WibClock.ZONE)
                            .format(next.kickoffUtc),
                        style = secondaryStyle,
                    )
                }
            }
            else -> Text(text = "Kick-off TBC", style = secondaryStyle)
        }
    }
}

/** Favorite next match block for MEDIUM/TALL: two rows incl. countdown + position. */
@Composable
private fun ShortBody(data: WidgetData) {
    val next = data.nextMatch
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (next == null) {
                Text(text = "No upcoming match found for this season.", style = secondaryStyle, modifier = GlanceModifier.defaultWeight())
            } else {
                val homeIsFav = next.homeTeam.id == data.favoriteTeamId
                val opponent = if (homeIsFav) next.awayTeam else next.homeTeam
                val oppAbbr = opponent.abbreviation.ifBlank { opponent.name.take(3).uppercase(java.util.Locale.ENGLISH) }
                val favAbbr = data.favoriteName.take(3).uppercase(java.util.Locale.ENGLISH)
                WidgetBadge(
                    teamId = data.favoriteTeamId,
                    teamName = data.favoriteName,
                    abbreviation = favAbbr,
                    size = 22.dp,
                )
                Spacer(GlanceModifier.width(6.dp))
                Text(
                    text = (if (homeIsFav) "H · " else "A · ") + favAbbr + " vs " + oppAbbr,
                    style = titleStyle,
                    modifier = GlanceModifier.defaultWeight(),
                )
                when {
                    next.status == MatchStatus.POSTPONED -> Text(
                        text = "Postponed",
                        style = TextStyle(color = ColorProvider(WidgetWarning), fontSize = 10.sp),
                    )
                    data.nextMatchMasked -> Text(
                        text = if (next.isFinished) "FT · TAP TO REVEAL" else "LIVE · SCORE HIDDEN",
                        style = TextStyle(color = ColorProvider(WidgetTextSecondary), fontWeight = FontWeight.Bold, fontSize = 11.sp),
                    )
                    next.isLive -> if (next.hasScore) {
                        Text(
                            text = "${next.homeScore} – ${next.awayScore}",
                            style = TextStyle(color = ColorProvider(WidgetLive), fontWeight = FontWeight.Bold, fontSize = 12.sp),
                        )
                    } else {
                        Text(text = statusLine(next), style = TextStyle(color = ColorProvider(WidgetLive), fontWeight = FontWeight.Bold, fontSize = 10.sp))
                    }
                    next.kickoffUtc != null -> Text(
                        text = java.time.format.DateTimeFormatter
                            .ofPattern("EEE d MMM · HH:mm", java.util.Locale.ENGLISH)
                            .withZone(WibClock.ZONE)
                            .format(next.kickoffUtc) + " WIB",
                        style = secondaryStyle,
                    )
                    else -> Text(text = "Kick-off TBC", style = secondaryStyle)
                }
            }
        }
        // Micro match drama: one-line goal & red-card timeline under the score.
        if (!data.nextMatchMasked && data.microTimeline != null) {
            Spacer(GlanceModifier.height(2.dp))
            Text(
                text = data.microTimeline!!,
                style = TextStyle(color = ColorProvider(WidgetAccent), fontSize = 9.sp),
                maxLines = 1,
            )
        }
        Spacer(GlanceModifier.height(6.dp))
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val countdown = next?.kickoffUtc?.let { WibClock.countdownTo(it, WibClock.now()) }
            when {
                next != null && next.isLive -> Text(
                    text = statusLine(next),
                    style = TextStyle(color = ColorProvider(WidgetLive), fontSize = 10.sp),
                    modifier = GlanceModifier.defaultWeight(),
                )
                next != null && next.status == MatchStatus.POSTPONED -> Text(
                    text = "New kick-off to be confirmed",
                    style = secondaryStyle,
                    modifier = GlanceModifier.defaultWeight(),
                )
                countdown != null -> Text(
                    text = "In " + countdownParts(countdown),
                    style = countdownStyle,
                    modifier = GlanceModifier.defaultWeight(),
                )
                else -> Text(text = "Countdown unavailable", style = secondaryStyle, modifier = GlanceModifier.defaultWeight())
            }
            val positionText = data.positionEntry?.let {
                "${it.team.abbreviation.ifBlank { it.team.name.take(3) }}  #${it.rank} · ${it.points} pts"
            }
            when {
                positionText != null -> Text(text = positionText, style = headerStyle)
                data.matchdayShort != null -> Text(text = data.matchdayShort!!, style = secondaryStyle)
            }
        }
    }
}

@Composable
private fun Header(data: WidgetData, showPosition: Boolean) {
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Image(
            provider = ImageProvider(R.drawable.nextlaga_logotype),
            contentDescription = "NextLaga",
            modifier = GlanceModifier.height(16.dp),
            contentScale = ContentScale.Fit,
        )
        Spacer(GlanceModifier.defaultWeight())
        if (showPosition) {
            data.positionEntry?.let { entry ->
                Text(
                    text = "${entry.team.abbreviation.ifBlank { entry.team.name.take(3) }} #${entry.rank} · ${entry.points}",
                    style = posStyle,
                )
                Spacer(GlanceModifier.width(8.dp))
            }
        }
        if (data.liveMatches.isNotEmpty()) {
            LivePill()
        }
        Spacer(GlanceModifier.width(8.dp))
        Text(
            text = "↻",
            style = TextStyle(color = ColorProvider(WidgetTextSecondary), fontSize = 13.sp),
            modifier = GlanceModifier.clickable(actionRunCallback<WidgetRefreshAction>()),
        )
    }
    Text(
        text = if (data.lastUpdatedMillis > 0) {
            "Updated ${WibClock.formatLastUpdated(data.lastUpdatedMillis)}"
        } else {
            "Not updated yet"
        },
        style = secondaryStyle,
    )
}

@Composable
private fun LivePill() {
    Row(
        modifier = GlanceModifier
            .background(ColorProvider(WidgetLiveContainer))
            .cornerRadius(8.dp)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = GlanceModifier
                .size(6.dp)
                .background(ColorProvider(WidgetLive))
                .cornerRadius(3.dp),
        ) {}
        Spacer(GlanceModifier.width(4.dp))
        Text(
            text = "LIVE",
            style = TextStyle(color = ColorProvider(WidgetLive), fontSize = 10.sp, fontWeight = FontWeight.Bold),
        )
    }
}

/** Plain (non-composable) status label for widget use. */
private fun statusLine(match: Match): String = when (match.status) {
    MatchStatus.HALF_TIME -> "Half Time"
    else -> "LIVE" + (match.clock?.let { " · $it" } ?: "")
}

/** Compact "2d 04h 31m" fragment from the countdown triple. */
private fun countdownParts(parts: Triple<Long, Long, Long>): String =
    "${parts.first}d ${parts.second.toString().padStart(2, '0')}h " +
        parts.third.toString().padStart(2, '0') + "m"

/**
 * Today's fixtures — the full WIB calendar day, in every tier. [maxRows]
 * bounds rendering by the widget's real height; anything beyond is
 * summarized as "+N more" so rows are never silently clipped.
 */
@Composable
private fun FixtureList(data: WidgetData, maxRows: Int, showLabel: Boolean) {
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        if (showLabel) {
            Text(text = "TODAY (WIB)", style = headerStyle)
            Spacer(GlanceModifier.height(5.dp))
        }
        val matches = data.todayMatches
        if (matches.isEmpty()) {
            Text(text = "No fixtures today.", style = secondaryStyle)
        } else {
            matches.take(maxRows).forEach { match ->
                FixtureLine(match, data.favoriteTeamId, data)
                Spacer(GlanceModifier.height(3.dp))
            }
            val remaining = matches.size - maxRows
            if (remaining > 0) {
                Text(text = "+$remaining more — resize the widget taller", style = secondaryStyle)
            }
        }
    }
}

/** One compact fixture line: abbreviation — crest — center — crest — abbreviation. */
@Composable
private fun FixtureLine(match: Match, favoriteTeamId: String, data: WidgetData? = null) {
    val favorite = favoriteTeamId.isNotEmpty() && match.involves(favoriteTeamId)
    val isRival = data != null && !match.involves(favoriteTeamId) &&
        (match.homeTeam.id in data.rivalTeamIds || match.awayTeam.id in data.rivalTeamIds)
    val masked = data != null && WidgetDataProvider.isRowMasked(data, match)
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val home = match.homeTeam.abbreviation.ifBlank { match.homeTeam.name.take(3) }
        val away = match.awayTeam.abbreviation.ifBlank { match.awayTeam.name.take(3) }
        Text(
            text = home,
            style = TextStyle(
                color = ColorProvider(if (match.homeTeam.id == favoriteTeamId) WidgetAccent else WidgetTextPrimary),
                fontSize = 10.sp,
                fontWeight = if (favorite) FontWeight.Bold else FontWeight.Normal,
                textAlign = androidx.glance.text.TextAlign.End,
            ),
            modifier = GlanceModifier.defaultWeight(),
        )
        Spacer(GlanceModifier.width(4.dp))
        WidgetBadge(match.homeTeam.id, match.homeTeam.name, home, 14.dp)
        Spacer(GlanceModifier.width(4.dp))
        Text(
            text = when {
                masked -> "? - ?"
                match.hasScore -> "${match.homeScore} – ${match.awayScore}"
                match.isLive -> "LIVE"
                match.kickoffUtc != null -> java.time.format.DateTimeFormatter
                    .ofPattern("HH:mm", java.util.Locale.ENGLISH)
                    .withZone(WibClock.ZONE)
                    .format(match.kickoffUtc)
                match.status == MatchStatus.POSTPONED -> "PP"
                else -> "vs"
            },
            style = TextStyle(
                color = ColorProvider(if (match.isLive) WidgetLive else WidgetTextSecondary),
                fontSize = 10.sp,
                fontWeight = if (match.isLive) FontWeight.Bold else FontWeight.Normal,
            ),
        )
        Spacer(GlanceModifier.width(4.dp))
        WidgetBadge(match.awayTeam.id, match.awayTeam.name, away, 14.dp)
        Spacer(GlanceModifier.width(4.dp))
        Text(
            text = away,
            style = TextStyle(
                color = ColorProvider(if (match.awayTeam.id == favoriteTeamId) WidgetAccent else WidgetTextPrimary),
                fontSize = 10.sp,
                fontWeight = if (favorite) FontWeight.Bold else FontWeight.Normal,
                textAlign = androidx.glance.text.TextAlign.Start,
            ),
            modifier = GlanceModifier.defaultWeight(),
        )
    }
    if (isRival) {
        Spacer(GlanceModifier.height(1.dp))
        Text(
            text = "RIVAL · table radar",
            style = TextStyle(color = ColorProvider(WidgetLive), fontSize = 8.sp),
            modifier = GlanceModifier.fillMaxWidth(),
            maxLines = 1,
        )
    }
}
