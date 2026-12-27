package id.nextlaga.app.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import id.nextlaga.app.data.repository.RefreshOutcome
import id.nextlaga.app.domain.model.Leagues
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "epl_match_center_settings")

/**
 * Default favorite club per product spec — ESPN's numeric team id for
 * Chelsea (verified against the live ESPN API; see docs/ESPN_MIGRATION.md).
 */
const val DEFAULT_FAVORITE_TEAM_ID = "363"
const val DEFAULT_FAVORITE_TEAM_NAME = "Chelsea"
const val DEFAULT_FAVORITE_LEAGUE_ID = "eng.1"

/**
 * One-time migration map: favorite club ids saved by the v1 API-Ninjas
 * backend ("soccer-<slug>") translated to ESPN's numeric team ids. Only ids
 * verified against the live ESPN API are listed; any other legacy id falls
 * back to the default club rather than silently matching the wrong team.
 */
private val LEGACY_TEAM_IDS = mapOf(
    "soccer-chelsea" to "363",
    "soccer-arsenal" to "359",
    "soccer-liverpool" to "364",
    "soccer-manchester-city" to "382",
    "soccer-manchester_united" to "360",
    "soccer-tottenham-hotspur" to "367",
    // Verified incidentally while testing the proxy against live ESPN data:
    "soccer-aston-villa" to "362",
    "soccer-everton" to "368",
    "soccer-sunderland" to "366",
    "soccer-leeds-united" to "357",
    "soccer-fulham" to "370",
    "soccer-coventry" to "388",
)

/** A followed club (multi-club favorites beyond the primary favorite). */
data class FollowedClub(
    val id: String,
    val name: String,
    val leagueId: String,
)

/**
 * User settings backed by Preferences DataStore.
 *
 * Beyond the primary favorite club (which owns the widget hero card) this
 * store carries the multi-league/club follow lists, the anti-spoiler mode
 * and the per-match score reveals (Rival Radar + Anti-Spoiler features).
 */
class SettingsRepository(private val context: Context) {

    private val gson = Gson()

    private object Keys {
        val FAVORITE_TEAM_ID = stringPreferencesKey("favorite_team_id")
        val FAVORITE_TEAM_NAME = stringPreferencesKey("favorite_team_name")
        val FAVORITE_TEAM_LEAGUE = stringPreferencesKey("favorite_team_league")
        val FOLLOWED_LEAGUES = stringPreferencesKey("followed_leagues")
        val FOLLOWED_CLUBS = stringPreferencesKey("followed_clubs")
        val SPOILER_FREE_MODE = booleanPreferencesKey("spoiler_free_mode")
        val REVEALED_EVENT_IDS = stringPreferencesKey("revealed_event_ids")
        val LAST_UPDATED_MILLIS = longPreferencesKey("last_updated_millis")
        val LAST_REFRESH_OUTCOME = stringPreferencesKey("last_refresh_outcome")
    }

    /**
     * The favorite club id, migrated to ESPN's numeric ids on read: v1's
     * "soccer-*" slugs are translated once here, and unknown legacy ids are
     * reset to the default club so a stale slug can never match no team.
     */
    val favoriteTeamId: Flow<String> = context.dataStore.data.map { prefs ->
        val stored = prefs[Keys.FAVORITE_TEAM_ID]
        when {
            stored == null -> DEFAULT_FAVORITE_TEAM_ID
            stored.startsWith("soccer-") -> LEGACY_TEAM_IDS[stored] ?: DEFAULT_FAVORITE_TEAM_ID
            else -> stored
        }
    }

    val favoriteTeamName: Flow<String> = context.dataStore.data.map {
        it[Keys.FAVORITE_TEAM_NAME] ?: DEFAULT_FAVORITE_TEAM_NAME
    }

    /**
     * The ESPN league slug the favorite club plays in (eng.1, esp.1, …).
     * Every favorite saved before the multi-league update was an EPL club,
     * so a missing or unknown league always resolves to the Premier League.
     */
    val favoriteTeamLeagueId: Flow<String> = context.dataStore.data.map { prefs ->
        val stored = prefs[Keys.FAVORITE_TEAM_LEAGUE]
        if (stored != null && stored in Leagues.ids) stored else DEFAULT_FAVORITE_LEAGUE_ID
    }

    /**
     * Leagues the combined Today & Upcoming feeds aggregate. Empty/legacy
     * stores resolve to a sensible default set (top leagues + the UCL).
     */
    val followedLeagueIds: Flow<Set<String>> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.FOLLOWED_LEAGUES]
        if (raw.isNullOrBlank()) {
            Leagues.DEFAULT_FOLLOWED
        } else {
            runCatching {
                gson.fromJson<Set<String>>(raw, object : TypeToken<Set<String>>() {}.type)
            }.getOrNull()
                ?.filter { it in Leagues.ids }
                ?.toSet()
                ?.takeIf { it.isNotEmpty() }
                ?: Leagues.DEFAULT_FOLLOWED
        }
    }

    /** Clubs followed beyond the primary favorite (multi-club favorites). */
    val followedClubs: Flow<List<FollowedClub>> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.FOLLOWED_CLUBS]
        if (raw.isNullOrBlank()) emptyList()
        else runCatching {
            gson.fromJson<List<FollowedClub>>(raw, object : TypeToken<List<FollowedClub>>() {}.type)
        }.getOrNull().orEmpty().filter { it.id.isNotBlank() }
    }

    /** Anti-spoiler mode: masks scores of late-night (00:00–06:30 WIB) matches. */
    val spoilerFreeMode: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.SPOILER_FREE_MODE] ?: false
    }

    /** Match ids whose scores the user explicitly revealed while masked. */
    val revealedEventIds: Flow<Set<String>> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.REVEALED_EVENT_IDS]
        if (raw.isNullOrBlank()) emptySet()
        else runCatching {
            gson.fromJson<Set<String>>(raw, object : TypeToken<Set<String>>() {}.type)
        }.getOrNull().orEmpty()
    }

    /** Milliseconds since epoch of the last successful refresh (any endpoint). */
    val lastUpdatedMillis: Flow<Long> = context.dataStore.data.map {
        it[Keys.LAST_UPDATED_MILLIS] ?: 0L
    }

    /** Full outcome of the last refresh attempt, for the Connection Status screen. */
    val lastRefreshOutcome: Flow<RefreshOutcome?> = context.dataStore.data.map { prefs ->
        prefs[Keys.LAST_REFRESH_OUTCOME]?.let { json ->
            runCatching { gson.fromJson(json, RefreshOutcome::class.java) }.getOrNull()
        }
    }

    /** Picks the favorite club together with the league it plays in. */
    suspend fun setFavoriteTeam(teamId: String, teamName: String, leagueId: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.FAVORITE_TEAM_ID] = teamId
            prefs[Keys.FAVORITE_TEAM_NAME] = teamName
            if (leagueId in Leagues.ids) prefs[Keys.FAVORITE_TEAM_LEAGUE] = leagueId
        }
    }

    /** Replaces the followed-leagues set (validated against the registry). */
    suspend fun setFollowedLeagues(leagueIds: Set<String>) {
        context.dataStore.edit { prefs ->
            prefs[Keys.FOLLOWED_LEAGUES] = gson.toJson(leagueIds.filter { it in Leagues.ids }.toSet())
        }
    }

    /** Adds [club] to the followed list (no-op when already present). */
    suspend fun followClub(club: FollowedClub) {
        context.dataStore.edit { prefs ->
            val current = currentClubs(prefs[Keys.FOLLOWED_CLUBS])
            if (current.none { it.id == club.id }) {
                prefs[Keys.FOLLOWED_CLUBS] = gson.toJson(current + club)
            }
        }
    }

    /** Removes a followed club by id. */
    suspend fun unfollowClub(clubId: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.FOLLOWED_CLUBS] = gson.toJson(currentClubs(prefs[Keys.FOLLOWED_CLUBS]).filterNot { it.id == clubId })
        }
    }

    suspend fun setSpoilerFreeMode(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SPOILER_FREE_MODE] = enabled
            // Turning the mode off clears all reveals — nothing to reveal.
            if (!enabled) prefs[Keys.REVEALED_EVENT_IDS] = gson.toJson(emptySet<String>())
        }
    }

    /** Records a user tap on "Reveal Score" for a masked match. */
    suspend fun revealEvent(eventId: String) {
        context.dataStore.edit { prefs ->
            val current = currentIds(prefs[Keys.REVEALED_EVENT_IDS])
            if (eventId !in current) {
                prefs[Keys.REVEALED_EVENT_IDS] = gson.toJson(current + eventId)
            }
        }
    }

    suspend fun recordRefreshOutcome(outcome: RefreshOutcome) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LAST_REFRESH_OUTCOME] = gson.toJson(outcome)
            if (outcome.anyDataAvailable) {
                prefs[Keys.LAST_UPDATED_MILLIS] = outcome.fetchedAtMillis
            }
        }
    }

    private fun currentClubs(raw: String?): List<FollowedClub> =
        if (raw.isNullOrBlank()) emptyList()
        else runCatching {
            gson.fromJson<List<FollowedClub>>(raw, object : TypeToken<List<FollowedClub>>() {}.type)
        }.getOrNull().orEmpty()

    private fun currentIds(raw: String?): Set<String> =
        if (raw.isNullOrBlank()) emptySet()
        else runCatching {
            gson.fromJson<Set<String>>(raw, object : TypeToken<Set<String>>() {}.type)
        }.getOrNull().orEmpty()
}
