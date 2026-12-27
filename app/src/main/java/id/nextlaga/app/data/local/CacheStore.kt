package id.nextlaga.app.data.local

import android.content.Context
import id.nextlaga.app.data.api.FullScheduleEnvelopeDto
import id.nextlaga.app.data.api.MatchDto
import id.nextlaga.app.data.api.MatchSummaryDto
import id.nextlaga.app.data.api.StandingsRowDto
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class CachedStandings(
    val fetchedAtMillis: Long,
    val leagueId: String,
    val rows: List<StandingsRowDto> = emptyList(),
    /** Grouped tables for multi-group competitions (UCL phases, WC groups). */
    val groups: List<CachedStandingsGroup> = emptyList(),
)

data class CachedStandingsGroup(
    val name: String? = null,
    val rows: List<StandingsRowDto> = emptyList(),
)

data class CachedFullSchedule(
    val fetchedAtMillis: Long,
    val leagueId: String,
    val season: String,
    val envelope: FullScheduleEnvelopeDto,
)

/** Wrapper adding a timestamp to the per-match summary cache. */
data class CachedSummary(
    val fetchedAtMillis: Long,
    val summary: MatchSummaryDto,
)

/**
 * Cached payload of the favorite club's season matches. [teamId] records which
 * club the cache belongs to so switching clubs invalidates stale data.
 */
data class CachedMatches(
    val fetchedAtMillis: Long,
    val teamId: String? = null,
    val matches: List<MatchDto> = emptyList(),
    /** ESPN league slug the today-window cache belongs to (null = n/a). */
    val leagueId: String? = null,
)

/**
 * Persistent JSON cache of the latest successful API responses, written to
 * filesDir. This is the single source of truth for the widget and for the
 * offline fallback: when the network is unavailable, the last known data
 * is still rendered and clearly timestamped.
 *
 * League-scoped payloads (today, standings, full schedule) are cached in
 * per-league files so the league switcher never thrashes a shared file.
 */
class CacheStore(private val context: Context, private val gson: Gson) {

    private object Files {
        const val FAVORITE_MATCHES = "cache_favorite_matches.json"
        const val MULTI_TODAY = "cache_multi_today.json"
        const val TEAM_FULL = "cache_team_full.json"
        const val SUMMARY_PREFIX = "cache_summary_"
        const val TODAY_PREFIX = "cache_today_"
        const val STANDINGS_PREFIX = "cache_standings_"
        const val FULL_SCHEDULE_PREFIX = "cache_full_schedule_"
    }

    private fun file(name: String): File = File(context.filesDir, name)

    private suspend fun <T> read(name: String, type: Class<T>): T? = withContext(Dispatchers.IO) {
        runCatching {
            val f = file(name)
            if (!f.exists()) null else gson.fromJson(f.readText(), type)
        }.getOrNull()
    }

    private suspend fun <T> write(name: String, value: T) = withContext(Dispatchers.IO) {
        runCatching {
            val f = file(name)
            val tmp = File(context.filesDir, "$name.tmp")
            tmp.writeText(gson.toJson(value))
            if (!tmp.renameTo(f)) {
                tmp.copyTo(f, overwrite = true)
                tmp.delete()
            }
        }.getOrNull()
        Unit
    }

    private fun slugTag(leagueId: String) = leagueId.replace(Regex("[^a-z0-9]"), "_")

    // ---------- favorite club season (single club at a time) ----------

    suspend fun readFavoriteMatches(): CachedMatches? =
        read(Files.FAVORITE_MATCHES, CachedMatches::class.java)

    suspend fun saveFavoriteMatches(matches: List<MatchDto>, teamId: String, fetchedAtMillis: Long) {
        write(Files.FAVORITE_MATCHES, CachedMatches(fetchedAtMillis, teamId, matches))
    }

    // ---------- per-league today window ----------

    suspend fun readTodayMatches(leagueId: String): CachedMatches? =
        read(Files.TODAY_PREFIX + slugTag(leagueId) + ".json", CachedMatches::class.java)
            ?.takeIf { it.leagueId == leagueId }

    suspend fun saveTodayMatches(matches: List<MatchDto>, fetchedAtMillis: Long, leagueId: String) {
        write(Files.TODAY_PREFIX + slugTag(leagueId) + ".json", CachedMatches(fetchedAtMillis, null, matches, leagueId))
    }

    // ---------- combined multi-league today window ----------

    suspend fun readMultiToday(): CachedMatches? =
        read(Files.MULTI_TODAY, CachedMatches::class.java)

    suspend fun saveMultiToday(matches: List<MatchDto>, fetchedAtMillis: Long, leagues: Set<String>) {
        write(Files.MULTI_TODAY, CachedMatches(fetchedAtMillis, leagues.joinToString(","), matches, null))
    }

    // ---------- per-league standings ----------

    suspend fun readStandings(leagueId: String): CachedStandings? =
        read(Files.STANDINGS_PREFIX + slugTag(leagueId) + ".json", CachedStandings::class.java)
            ?.takeIf { it.leagueId == leagueId }

    suspend fun saveStandings(
        leagueId: String,
        fetchedAtMillis: Long,
        rows: List<StandingsRowDto>,
        groups: List<CachedStandingsGroup> = emptyList(),
    ) {
        write(Files.STANDINGS_PREFIX + slugTag(leagueId) + ".json", CachedStandings(fetchedAtMillis, leagueId, rows, groups))
    }

    // ---------- per-league full-season schedule ----------

    suspend fun readFullSchedule(leagueId: String): CachedFullSchedule? =
        read(Files.FULL_SCHEDULE_PREFIX + slugTag(leagueId) + ".json", CachedFullSchedule::class.java)
            ?.takeIf { it.leagueId == leagueId }

    suspend fun saveFullSchedule(leagueId: String, season: String, envelope: FullScheduleEnvelopeDto) {
        write(Files.FULL_SCHEDULE_PREFIX + slugTag(leagueId) + ".json", CachedFullSchedule(System.currentTimeMillis(), leagueId, season, envelope))
    }

    // ---------- club cross-competition schedule ----------

    suspend fun readTeamFull(teamId: String): CachedMatches? =
        read(Files.TEAM_FULL, CachedMatches::class.java)?.takeIf { it.teamId == teamId }

    suspend fun saveTeamFull(matches: List<MatchDto>, teamId: String, fetchedAtMillis: Long) {
        write(Files.TEAM_FULL, CachedMatches(fetchedAtMillis, teamId, matches))
    }

    // ---------- per-match summary (key events + H2H) ----------

    suspend fun readSummary(eventId: String): CachedSummary? =
        read(Files.SUMMARY_PREFIX + eventId.replace(Regex("\\D"), "") + ".json", CachedSummary::class.java)

    suspend fun saveSummary(eventId: String, summary: MatchSummaryDto) {
        write(Files.SUMMARY_PREFIX + eventId.replace(Regex("\\D"), "") + ".json", CachedSummary(System.currentTimeMillis(), summary))
    }
}
