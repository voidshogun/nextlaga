package id.nextlaga.app.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import id.nextlaga.app.data.api.ApiClient
import id.nextlaga.app.data.api.NextLagaApiService
import id.nextlaga.app.data.api.MatchDto
import id.nextlaga.app.data.api.StandingsRowDto
import id.nextlaga.app.data.local.CacheStore
import id.nextlaga.app.data.local.CachedFullSchedule
import id.nextlaga.app.data.local.CachedMatches
import id.nextlaga.app.data.local.CachedStandings
import id.nextlaga.app.data.local.CachedStandingsGroup
import id.nextlaga.app.data.local.CachedSummary
import id.nextlaga.app.data.preferences.SettingsRepository
import id.nextlaga.app.domain.model.Team
import id.nextlaga.app.domain.time.WibClock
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
 * All endpoints are league-scoped (ESPN slugs such as eng.1 or uefa.champions).
 *
 * Responsibilities:
 *  - Refreshes the combined multi-league today window (followed leagues),
 *    the favorite club's season and its league standings.
 *  - On-demand fetchers for the fan features: full season schedules, any
 *    league's standings, a club's cross-competition schedule and match
 *    summaries (key events + H2H) — each with its own offline cache.
 *  - Coalesces concurrent refreshes behind a mutex so overlapping callers
 *    (widget action, manual refresh, periodic worker) never issue duplicate
 *    requests.
 *  - Honors freshness TTLs to avoid unnecessary network calls; manual
 *    refreshes add ?fresh=1 so the proxy bypasses its own cache (live table
 *    on matchdays).
 */
class MatchCenterRepository(
    private val context: Context,
    private val settings: SettingsRepository,
    private val cache: CacheStore,
) {

    private val api: NextLagaApiService by lazy { ApiClient.create() }

    private val refreshMutex = Mutex()

    // ---------- cached data accessors (offline-safe) ----------

    suspend fun cachedTodayWindow(leagueId: String): CachedMatches? = cache.readTodayMatches(leagueId)

    suspend fun cachedMultiToday(): CachedMatches? = cache.readMultiToday()

    suspend fun cachedFavoriteMatches(): CachedMatches? = cache.readFavoriteMatches()

    suspend fun cachedStandings(leagueId: String): CachedStandings? = cache.readStandings(leagueId)

    suspend fun cachedFullSchedule(leagueId: String) = cache.readFullSchedule(leagueId)

    suspend fun cachedTeamFull(teamId: String): CachedMatches? = cache.readTeamFull(teamId)

    suspend fun cachedSummary(eventId: String): CachedSummary? = cache.readSummary(eventId)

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
            api.getStandingsV2(leagueId).body()?.rows.orEmpty().mapNotNull { it.toTeamOrNull() }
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
     * Refreshes all data sources for the followed leagues + favorite club.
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
        val followed = settings.followedLeagueIds.first() + league

        if (!force) {
            val multi = cache.readMultiToday()
            val favorite = cache.readFavoriteMatches()
            val standings = cache.readStandings(league)
            val multiFresh = multi != null && now - multi.fetchedAtMillis < TODAY_MATCHES_TTL_MILLIS
            val favoriteFresh = favorite != null &&
                now - favorite.fetchedAtMillis < SEASON_TTL_MILLIS
            // While a match is in play the table can change with every goal —
            // shorten the standings TTL so periodic refreshes keep it live.
            val liveNow = multi?.matches?.any { it.state == "in" } == true
            val standingsTtl = if (liveNow) STANDINGS_LIVE_TTL_MILLIS else SEASON_TTL_MILLIS
            val standingsFresh = standings != null &&
                now - standings.fetchedAtMillis < standingsTtl
            if (multiFresh && favoriteFresh && standingsFresh) {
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

        // 1) Combined multi-league today window (one proxy call, parallel
        //    upstream per league). The proxy merges UK dates D-1 + D per
        //    league so WIB early-morning kickoffs never disappear mid-game;
        //    the use cases filter by exact WIB calendar day downstream.
        var multiMatches: List<MatchDto>? = null
        if (followed.isNotEmpty()) {
            multiMatches = try {
                call("api/multi/today", statuses) {
                    api.getMultiToday(followed.joinToString(","), fresh = force)
                }?.matches
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (multiMatches != null) {
                cache.saveMultiToday(multiMatches, System.currentTimeMillis(), followed)
            }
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

        // 3) Standings of the favorite club's league (v2: groups + form).
        val standingsRows: List<StandingsRowDto>? = try {
            val envelope = call("api/football/standings", statuses) {
                api.getStandingsV2(league, fresh = force)
            }
            envelope?.let { env ->
                cache.saveStandings(
                    leagueId = league,
                    fetchedAtMillis = System.currentTimeMillis(),
                    rows = env.rows,
                    groups = env.groups.map { CachedStandingsGroup(it.name, it.rows) },
                )
                env.rows
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        val anyData = multiMatches != null || favoriteMatches != null || standingsRows != null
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

    // ---------- on-demand fetchers (fan features) ----------

    /**
     * Full-season schedule for [leagueId], 12 h TTL. Returns the cached
     * envelope plus whether it came from cache (stale = offline).
     */
    suspend fun fullSeason(leagueId: String, force: Boolean = false): Pair<CachedFullSchedule?, Boolean>? {
        val cached = cache.readFullSchedule(leagueId)
        if (!force && cached != null && System.currentTimeMillis() - cached.fetchedAtMillis < FULL_SCHEDULE_TTL_MILLIS) {
            return Pair(cached, false)
        }
        if (!isOnline() && cached != null) return Pair(cached, true)
        return try {
            val envelope = api.getFullSchedule(leagueId, fresh = force).body() ?: return cached?.let { Pair(it, true) }
            cache.saveFullSchedule(leagueId, envelope.season ?: "", envelope)
            Pair(cache.readFullSchedule(leagueId) ?: cached, false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            cached?.let { Pair(it, true) }
        }
    }

    /**
     * Standings for any league (league switcher), 30 min TTL; 5 min while a
     * match in that league is in play (every goal can shift the table).
     */
    suspend fun standings(leagueId: String, force: Boolean = false): Pair<CachedStandings?, Boolean>? {
        val cached = cache.readStandings(leagueId)
        val multi = cache.readMultiToday()
        val liveInLeague = multi?.matches
            ?.filter { it.league == leagueId }
            ?.any { it.state == "in" } == true
        val ttl = when {
            liveInLeague -> STANDINGS_LIVE_TTL_MILLIS
            else -> SEASON_TTL_MILLIS
        }
        if (!force && cached != null && System.currentTimeMillis() - cached.fetchedAtMillis < ttl) {
            return Pair(cached, false)
        }
        if (!isOnline() && cached != null) return Pair(cached, true)
        return try {
            val envelope = api.getStandingsV2(leagueId, fresh = force).body() ?: return cached?.let { Pair(it, true) }
            cache.saveStandings(
                leagueId = leagueId,
                fetchedAtMillis = System.currentTimeMillis(),
                rows = envelope.rows,
                groups = envelope.groups.map { CachedStandingsGroup(it.name, it.rows) },
            )
            Pair(cache.readStandings(leagueId) ?: cached, false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            cached?.let { Pair(it, true) }
        }
    }

    /**
     * Today's fixtures for one league (the league switcher's Today tab),
     * 15 min TTL / 30 s while any match is live. Also kept per-league for
     * offline fallback.
     */
    suspend fun todayWindow(leagueId: String, force: Boolean = false): Pair<CachedMatches?, Boolean>? {
        val cached = cache.readTodayMatches(leagueId)
        val liveNow = cached?.matches?.any { it.state == "in" } == true
        val ttl = if (liveNow) TODAY_MATCHES_LIVE_TTL_MILLIS else TODAY_MATCHES_TTL_MILLIS
        if (!force && cached != null && System.currentTimeMillis() - cached.fetchedAtMillis < ttl) {
            return Pair(cached, false)
        }
        if (!isOnline() && cached != null) return Pair(cached, true)
        return try {
            val envelope = api.getToday(leagueId, fresh = force).body() ?: return cached?.let { Pair(it, true) }
            cache.saveTodayMatches(envelope.matches, System.currentTimeMillis(), leagueId)
            Pair(cache.readTodayMatches(leagueId) ?: cached, false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            cached?.let { Pair(it, true) }
        }
    }

    /**
     * A club's season across its league + cups/continental competitions,
     * 6 h TTL — or 60 s while one of its matches is inside the live window.
     */
    suspend fun teamFullSchedule(teamId: String, leagueId: String, force: Boolean = false): Pair<CachedMatches?, Boolean>? {
        val cached = cache.readTeamFull(teamId)
        val liveNow = cached?.matches?.any {
            val t = WibClock.parseKickoffUtc(it.kickoffUtc)
            val now = System.currentTimeMillis()
            t != null && t.toEpochMilli() > now - 3.5 * 3600e3 && t.toEpochMilli() < now + 3 * 3600e3
        } == true
        val ttl = if (liveNow) TEAM_FULL_LIVE_TTL_MILLIS else TEAM_FULL_TTL_MILLIS
        if (!force && cached != null && System.currentTimeMillis() - cached.fetchedAtMillis < ttl) {
            return Pair(cached, false)
        }
        if (!isOnline() && cached != null) return Pair(cached, true)
        return try {
            val envelope = api.getTeamFullSchedule(leagueId, teamId, fresh = force).body()
                ?: return cached?.let { Pair(it, true) }
            cache.saveTeamFull(envelope.matches, teamId, System.currentTimeMillis())
            Pair(cache.readTeamFull(teamId) ?: cached, false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            cached?.let { Pair(it, true) }
        }
    }

    /**
     * Match summary (key events + H2H). TTL mirrors the proxy: 45 s live,
     * 24 h finished, 6 h upcoming.
     */
    suspend fun matchSummary(eventId: String, leagueId: String, force: Boolean = false): MatchSummaryResult? {
        val cached = cache.readSummary(eventId)
        if (!force && cached != null) {
            val ttl = when (cached.summary.state) {
                "in" -> SUMMARY_LIVE_TTL_MILLIS
                "post" -> SUMMARY_POST_TTL_MILLIS
                else -> SUMMARY_PRE_TTL_MILLIS
            }
            if (System.currentTimeMillis() - cached.fetchedAtMillis < ttl) {
                return MatchSummaryResult(cached.summary, stale = false)
            }
        }
        if (!isOnline() && cached != null) return MatchSummaryResult(cached.summary, stale = true)
        return try {
            val dto = api.getMatchSummary(leagueId, eventId, fresh = force).body()
                ?: return cached?.let { MatchSummaryResult(it.summary, stale = true) }
            cache.saveSummary(eventId, dto)
            MatchSummaryResult(dto, stale = false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            cached?.let { MatchSummaryResult(it.summary, stale = true) }
        }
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
        const val TODAY_MATCHES_LIVE_TTL_MILLIS = 30 * 1000L
        const val SEASON_TTL_MILLIS = 30 * 60 * 1000L
        const val STANDINGS_LIVE_TTL_MILLIS = 5 * 60 * 1000L
        const val FULL_SCHEDULE_TTL_MILLIS = 12 * 60 * 60 * 1000L
        const val TEAM_FULL_TTL_MILLIS = 6 * 60 * 60 * 1000L
        const val TEAM_FULL_LIVE_TTL_MILLIS = 60 * 1000L
        const val SUMMARY_LIVE_TTL_MILLIS = 45 * 1000L
        const val SUMMARY_PRE_TTL_MILLIS = 6 * 60 * 60 * 1000L
        const val SUMMARY_POST_TTL_MILLIS = 24 * 60 * 60 * 1000L
    }
}

/** Summary fetch result: the DTO plus whether it was served from cache. */
data class MatchSummaryResult(
    val summary: id.nextlaga.app.data.api.MatchSummaryDto,
    val stale: Boolean,
)
