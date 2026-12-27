package com.example.eplmatchcenter.domain.model

/**
 * A league the app can follow. [id] is ESPN's league slug, [totalRounds] is
 * the length of a full double round-robin season (used for "Matchday X of N").
 */
data class League(
    val id: String,
    val label: String,
    val totalRounds: Int,
)

object Leagues {

    /** All leagues the caching proxy serves (must match proxy/server.js). */
    val ALL = listOf(
        League("eng.1", "Premier League", 38),
        League("esp.1", "Spanish LaLiga", 38),
        League("ita.1", "Italian Serie A", 38),
        League("ger.1", "German Bundesliga", 34),
        League("fra.1", "French Ligue 1", 34),
        League("ned.1", "Dutch Eredivisie", 34),
    )

    const val DEFAULT_ID = "eng.1"

    val ids: Set<String> = ALL.map { it.id }.toSet()

    /** League for an ESPN slug, falling back to the Premier League. */
    fun byId(id: String?): League = ALL.firstOrNull { it.id == id } ?: ALL.first()
}
