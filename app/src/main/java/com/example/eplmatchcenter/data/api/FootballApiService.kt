package com.example.eplmatchcenter.data.api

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
interface FootballApiService {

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
}
