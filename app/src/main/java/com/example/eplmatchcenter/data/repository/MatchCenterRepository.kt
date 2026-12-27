package com.example.eplmatchcenter.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.eplmatchcenter.data.api.ApiClient
import com.example.eplmatchcenter.data.api.FootballApiService
import com.example.eplmatchcenter.data.api.MatchDto
import com.example.eplmatchcenter.data.api.StandingsRowDto
import com.example.eplmatchcenter.data.local.CacheStore
import com.example.eplmatchcenter.data.local.CachedMatches
import com.example.eplmatchcenter.data.local.CachedStandings
import com.example.eplmatchcenter.data.preferences.SettingsRepository
import com.example.eplmatchcenter.domain.model.Team
import com.example.eplmatchcenter.domain.time.WibClock
import com.google.gson.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.Response
import java.io.IOException

/** Error surfaced by [MatchCenterRepository.call] with its HTTP code (if any). */
class ApiException(val httpCode: Int?, message: String) : Exception(message)

/**
 * Single source of truth for football data, fetched through the app's own
 * caching proxy (see proxy/server.js — no API keys, real live scores).
 *
 * All endpoints are scoped to the favorite club's league (an ESPN slug such
 * as eng.1 or idn.1) — the league follows the club picked in My Club.
 *
 * Responsibilities:
 *  - Refreshes today's fixture window, the favorite club's season and the
 *    league standings from the proxy (three calls).
 *  - Coalesces concurrent refreshes behind a mutex so overlapping callers
 *    (widget action, manual refresh, periodic worker) never issue duplicate
 *    requests.
 *  - Honors freshness TTLs to avoid unnecessary network calls; manual
 *    refreshes add ?fresh=1 so the proxy bypasses its own cache (live table
 *    on matchdays).
 *  - Persists every successful response via [CacheStore] for offline fallback.
 */
class MatchCenterRepository(
    private val context: Context,
    private val settings: SettingsRepository,
    private val cache: CacheStore,
) {

    private val api: FootballApiService by lazy { ApiClient.create() }

    private val refreshMutex = Mutex()

    // ---------- cached data accessors (offline-safe) ----------

    suspend fun cachedTodayWindow(leagueId: String): CachedMatches? = cache.readTodayMatches(leagueId)

    suspend fun cachedFavoriteMatches(): CachedMatches? = cache.readFavoriteMatches()

    suspend fun cachedStandings(leagueId: String): CachedStandings? = cache.readStandings(leagueId)

    /**
     * Clubs of [leagueId] for the favorite-club picker: cached standings rows
     * when available, otherwise a live standings fetch for that league
     * (bypasses the main refresh flow and is not recorded in the outcome).
     */
    suspend fun clubsForLeague(leagueId: String): List<Team> {
        val fromCache = cache.readStandings(leagueId)?.rows.orEmpty().mapNotNull { it.toTeamOrNull() }
        if (fromCache.isNotEmpty()) return fromCache
        if (!isOnline()) return emptyList()
        return try {
            api.getStandings(leagueId).body()?.rows.orEmpty().mapNotNull { it.toTeamOrNull() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun StandingsRowDto.toTeamOrNull(): Team? {
        val t = team ?: return null
        val id = t.id ?: return null
        return Team(id, t.name ?: t.shortName ?: id, t.shortName ?: "")
    }

    // ---------- refresh ----------

    /**
     * Refreshes all data sources for the favorite club's league.
     *
     * @param force when false, endpoints whose cache is younger than their
     *        TTL are skipped (no duplicate requests). When true, the proxy
     *        is asked for fresh (cache-bypassing) responses so a manual
     *        refresh shows truly live scores and table positions.
     */
    suspend fun refresh(force: Boolean): RefreshOutcome = refreshMutex.withLock {
        val statuses = mutableListOf<EndpointStatus>()
        val now = System.currentTimeMillis()
        val league = settings.favoriteTeamLeagueId.first()

        if (!force) {
            val today = cache.readTodayMatches(league)
            val favorite = cache.readFavoriteMatches()
            val standings = cache.readStandings(league)
            val todayFresh = today != null && now - today.fetchedAtMillis < TODAY_MATCHES_TTL_MILLIS
            val favoriteFresh = favorite != null &&
                now - favorite.fetchedAtMillis < SEASON_TTL_MILLIS
            // While a match is in play the table can change with every goal —
            // shorten the standings TTL so periodic refreshes keep it live.
            val liveNow = today?.matches?.any { it.state == "in" } == true
            val standingsTtl = if (liveNow) STANDINGS_LIVE_TTL_MILLIS else SEASON_TTL_MILLIS
            val standingsFresh = standings != null &&
                now - standings.fetchedAtMillis < standingsTtl
            if (todayFresh && favoriteFresh && standingsFresh) {
                return RefreshOutcome(
                    success = true,
                    anyDataAvailable = true,
                    apiKeyMissing = false,
                    fetchedAtMillis = now,
                    endpoints = listOf(
                        EndpointStatus(
                            "cache",
                            ok = true,
                            httpCode = null,
                            message = "All cached data is fresh — no network request was needed.",
                        ),
                    ),
                )
            }
        }

        // 1) Today's fixture window. The proxy already merges UK dates D-1 and
        //    D (ESPN indexes matchdays by UK date; WIB late kickoffs belong to
        //    the previous UK day), so one call covers the whole WIB day. The
        //    use case filters by exact WIB date downstream.
        val todayMatches: List<MatchDto>? = try {
            val envelope = call("api/football/today", statuses) { api.getToday(league, fresh = force) }
            envelope?.matches
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (todayMatches != null) {
            cache.saveTodayMatches(todayMatches, System.currentTimeMillis(), league)
        }

        // 2) Favorite club's season (played + upcoming in one proxy call).
        val favoriteId = settings.favoriteTeamId.first()
        val favoriteMatches: List<MatchDto>? = try {
            val envelope = call("api/football/team/$favoriteId", statuses) {
                api.getTeamSchedule(favoriteId, league, fresh = force)
            }
            envelope?.matches
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (favoriteMatches != null) {
            cache.saveFavoriteMatches(favoriteMatches, favoriteId, System.currentTimeMillis())
        }

        // 3) League standings.
        val standingsRows: List<StandingsRowDto>? = try {
            call("api/football/standings", statuses) { api.getStandings(league, fresh = force) }?.rows
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (standingsRows != null) {
            cache.saveStandings(standingsRows, System.currentTimeMillis(), league)
        }

        val anyData = todayMatches != null || favoriteMatches != null || standingsRows != null
        val outcome = RefreshOutcome(
            success = anyData,
            anyDataAvailable = anyData,
            apiKeyMissing = false,
            fetchedAtMillis = System.currentTimeMillis(),
            endpoints = statuses.toList(),
        )
        settings.recordRefreshOutcome(outcome)
        outcome
    }

    // ---------- internals ----------

    /** Executes a proxy call, recording a normalized [EndpointStatus] for it. */
    private suspend fun <T> call(
        endpoint: String,
        statuses: MutableList<EndpointStatus>,
        block: suspend () -> Response<T>,
    ): T? {
        return try {
            val response = block()
            if (response.isSuccessful) {
                val body = response.body()
                if (body == null) {
                    statuses += EndpointStatus(endpoint, ok = false, httpCode = response.code(), message = RefreshMessages.EMPTY)
                    null
                } else {
                    statuses += EndpointStatus(endpoint, ok = true, httpCode = response.code(), message = null)
                    body
                }
            } else {
                statuses += EndpointStatus(
                    endpoint,
                    ok = false,
                    httpCode = response.code(),
                    message = errorMessageFor(response.code(), parseErrorBody(response)),
                )
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            statuses += EndpointStatus(endpoint, ok = false, httpCode = null, message = RefreshMessages.NETWORK)
            null
        } catch (e: Exception) {
            statuses += EndpointStatus(endpoint, ok = false, httpCode = null, message = e.message ?: "Unexpected error")
            null
        }
    }

    private fun parseErrorBody(response: Response<*>): String? = runCatching {
        val raw = response.errorBody()?.string()
        if (raw.isNullOrBlank()) return@runCatching null
        val element = ApiClient.gson.fromJson(raw, JsonObject::class.java)
        element?.get("error")?.takeIf { it.isJsonPrimitive }?.asString
    }.getOrNull()

    private fun errorMessageFor(code: Int, apiMessage: String?): String = when (code) {
        in 500..599 -> RefreshMessages.serverError(code)
        else -> apiMessage ?: "HTTP $code"
    }

    fun isOnline(): Boolean {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    companion object {
        const val TODAY_MATCHES_TTL_MILLIS = 5 * 60 * 1000L
        const val SEASON_TTL_MILLIS = 30 * 60 * 1000L
        const val STANDINGS_LIVE_TTL_MILLIS = 5 * 60 * 1000L
    }
}
