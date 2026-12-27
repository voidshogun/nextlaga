package id.nextlaga.app.data.api

import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * The app's own Express.js caching proxy (repo folder: proxy/), which fronts
 * ESPN's public soccer endpoints. No authentication — the proxy is the only
 * network boundary and adds the two-tier disk/memory cache plus the
 * normalized, compact JSON contract consumed here.
 *
 * Base URL comes from BuildConfig.PROXY_BASE_URL (see app/build.gradle.kts
 * and the project-root ".env" file). Defaults to http://10.0.2.2:3000/ so
 * the emulator reaches a proxy running on the host machine.
 *
 * Every route takes the ESPN league slug (?league=, e.g. eng.1, esp.1, idn.1)
 * and an optional ?fresh=1 — sent on manual refreshes so the proxy bypasses
 * its own cache and returns truly live data.
 */
interface NextLagaApiService {

    /** Today's fixture window (merged UK D-1 + D; the app filters by WIB day). */
    @GET("api/football/today")
    suspend fun getToday(
        @Query("league") league: String,
        @Query("fresh") fresh: Boolean? = null,
    ): Response<MatchesEnvelopeDto>

    /** League fixtures for the next ~9 days. */
    @GET("api/football/upcoming")
    suspend fun getUpcoming(
        @Query("league") league: String,
        @Query("fresh") fresh: Boolean? = null,
    ): Response<MatchesEnvelopeDto>

    /** One club's full season (played + upcoming), ESPN numeric team id (Chelsea = 363). */
    @GET("api/football/team/{teamId}")
    suspend fun getTeamSchedule(
        @Path("teamId") teamId: String,
        @Query("league") league: String,
        @Query("fresh") fresh: Boolean? = null,
    ): Response<MatchesEnvelopeDto>

    /** Full league table (used for the standings screen and the club picker). */
    @GET("api/football/standings")
    suspend fun getStandings(
        @Query("league") league: String,
        @Query("fresh") fresh: Boolean? = null,
    ): Response<StandingsEnvelopeDto>

    // ---------- v2 multi-league + fan-feature endpoints ----------

    /** Supported competitions catalog grouped by category (season + crest). */
    @GET("api/leagues")
    suspend fun getLeaguesCatalog(): Response<LeaguesCatalogDto>

    /** Entire season fixtures for a league, grouped by Matchweek/Round. */
    @GET("api/{league}/schedule/full")
    suspend fun getFullSchedule(
        @Path("league") league: String,
        @Query("season") season: String? = null,
        @Query("fresh") fresh: Boolean? = null,
    ): Response<FullScheduleEnvelopeDto>

    /** v2 standings: single table or groups, with form + momentum. */
    @GET("api/{league}/standings")
    suspend fun getStandingsV2(
        @Path("league") league: String,
        @Query("fresh") fresh: Boolean? = null,
    ): Response<StandingsEnvelopeDto>

    /** Today's matches across several leagues in one parallel call. */
    @GET("api/multi/today")
    suspend fun getMultiToday(
        @Query("leagues") leagues: String,
        @Query("fresh") fresh: Boolean? = null,
    ): Response<MatchesEnvelopeDto>

    /** A club's season across its league + continental/domestic cups. */
    @GET("api/{league}/team/{teamId}/full")
    suspend fun getTeamFullSchedule(
        @Path("league") league: String,
        @Path("teamId") teamId: String,
        @Query("fresh") fresh: Boolean? = null,
    ): Response<MatchesEnvelopeDto>

    /** Compact match summary: key events + last-5 H2H. */
    @GET("api/{league}/match/{eventId}/summary")
    suspend fun getMatchSummary(
        @Path("league") league: String,
        @Path("eventId") eventId: String,
        @Query("fresh") fresh: Boolean? = null,
    ): Response<MatchSummaryDto>
}
