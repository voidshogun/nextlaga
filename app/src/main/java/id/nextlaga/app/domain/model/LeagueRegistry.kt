package id.nextlaga.app.domain.model

/**
 * Competition category used by the league switcher and the catalog screen.
 */
enum class LeagueCategory(val label: String) {
    TOP_EUROPE("Top Europe"),
    CONTINENTAL("Continental & International"),
    DOMESTIC_CUP("Domestic Cups"),
}

/**
 * A competition the app can follow. [id] is ESPN's league slug.
 *
 * [totalRounds] is the double round-robin length (null for cups, whose
 * rounds are named: "League Phase", "Quarterfinals", …). [isCup] drives the
 * full-season grouping (cups group by round name, leagues by Matchweek).
 */
data class League(
    val id: String,
    val label: String,
    val shortCode: String,
    val category: LeagueCategory,
    val isCup: Boolean,
    val totalRounds: Int? = null,
)

object Leagues {

    /** All competitions the caching proxy serves (must match proxy/src/leagues.js). */
    val ALL = listOf(
        // Top Europe
        League("eng.1", "Premier League", "EPL", LeagueCategory.TOP_EUROPE, isCup = false, totalRounds = 38),
        League("esp.1", "La Liga", "LAL", LeagueCategory.TOP_EUROPE, isCup = false, totalRounds = 38),
        League("ita.1", "Serie A", "SEA", LeagueCategory.TOP_EUROPE, isCup = false, totalRounds = 38),
        League("ger.1", "Bundesliga", "BUN", LeagueCategory.TOP_EUROPE, isCup = false, totalRounds = 34),
        League("fra.1", "Ligue 1", "FL1", LeagueCategory.TOP_EUROPE, isCup = false, totalRounds = 34),
        League("ned.1", "Eredivisie", "ERE", LeagueCategory.TOP_EUROPE, isCup = false, totalRounds = 34),
        League("por.1", "Primeira Liga", "POR", LeagueCategory.TOP_EUROPE, isCup = false, totalRounds = 34),
        // Continental & International
        League("uefa.champions", "Champions League", "UCL", LeagueCategory.CONTINENTAL, isCup = true),
        League("uefa.europa", "Europa League", "UEL", LeagueCategory.CONTINENTAL, isCup = true),
        League("uefa.europa.conf", "Conference League", "UECL", LeagueCategory.CONTINENTAL, isCup = true),
        League("fifa.world", "World Cup", "WC", LeagueCategory.CONTINENTAL, isCup = true),
        // Domestic cups
        League("eng.fa", "FA Cup", "FAC", LeagueCategory.DOMESTIC_CUP, isCup = true),
        League("eng.league_cup", "Carabao Cup", "EFL", LeagueCategory.DOMESTIC_CUP, isCup = true),
        League("esp.copa_del_rey", "Copa del Rey", "CDR", LeagueCategory.DOMESTIC_CUP, isCup = true),
    )

    const val DEFAULT_ID = "eng.1"

    /** Leagues followed by default on the combined Today & Upcoming feeds. */
    val DEFAULT_FOLLOWED = setOf("eng.1", "esp.1", "ita.1", "ger.1", "uefa.champions")

    val ids: Set<String> = ALL.map { it.id }.toSet()

    /** League for an ESPN slug, falling back to the Premier League. */
    fun byId(id: String?): League = ALL.firstOrNull { it.id == id } ?: ALL.first()
}
