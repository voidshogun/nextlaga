package com.example.eplmatchcenter.data.local

import android.content.Context
import com.example.eplmatchcenter.data.api.MatchDto
import com.example.eplmatchcenter.data.api.StandingsRowDto
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class CachedStandings(
    val fetchedAtMillis: Long,
    val rows: List<StandingsRowDto>,
    /** ESPN league slug this table belongs to (null = legacy eng.1 cache). */
    val leagueId: String? = null,
)

/**
 * Persistent JSON cache of the latest successful API responses, written to
 * filesDir. This is the single source of truth for the widget and for the
 * offline fallback: when the network is unavailable, the last known data
 * is still rendered and clearly timestamped.
 */
class CacheStore(private val context: Context, private val gson: Gson) {

    private object Files {
        const val TODAY_MATCHES = "cache_today_matches.json"
        const val FAVORITE_MATCHES = "cache_favorite_matches.json"
        const val STANDINGS = "cache_standings.json"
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

    /**
     * Today's cached fixture window, only when it belongs to [leagueId].
     * Legacy caches without a league id are treated as eng.1 (the app was
     * Premier League-only before the multi-league update).
     */
    suspend fun readTodayMatches(leagueId: String): CachedMatches? =
        read(Files.TODAY_MATCHES, CachedMatches::class.java)
            ?.takeIf { (it.leagueId ?: "eng.1") == leagueId }

    suspend fun saveTodayMatches(matches: List<MatchDto>, fetchedAtMillis: Long, leagueId: String) {
        write(Files.TODAY_MATCHES, CachedMatches(fetchedAtMillis, teamId = null, matches, leagueId))
    }

    suspend fun readFavoriteMatches(): CachedMatches? =
        read(Files.FAVORITE_MATCHES, CachedMatches::class.java)

    suspend fun saveFavoriteMatches(matches: List<MatchDto>, teamId: String, fetchedAtMillis: Long) {
        write(Files.FAVORITE_MATCHES, CachedMatches(fetchedAtMillis, teamId, matches))
    }

    /** Cached table, only when it belongs to [leagueId] (see [readTodayMatches]). */
    suspend fun readStandings(leagueId: String): CachedStandings? =
        read(Files.STANDINGS, CachedStandings::class.java)
            ?.takeIf { (it.leagueId ?: "eng.1") == leagueId }

    suspend fun saveStandings(rows: List<StandingsRowDto>, fetchedAtMillis: Long, leagueId: String) {
        write(Files.STANDINGS, CachedStandings(fetchedAtMillis, rows, leagueId))
    }
}
