package com.example.eplmatchcenter.data.local

import com.example.eplmatchcenter.data.api.MatchDto

/**
 * Cached payload of the favorite club's season matches. [teamId] records which
 * club the cache belongs to so switching clubs invalidates stale data.
 */
data class CachedMatches(
    val fetchedAtMillis: Long,
    val teamId: String? = null,
    val matches: List<MatchDto> = emptyList(),
    /** ESPN league slug the today-window cache belongs to (null = legacy eng.1). */
    val leagueId: String? = null,
)
