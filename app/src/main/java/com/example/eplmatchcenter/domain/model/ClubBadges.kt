package com.example.eplmatchcenter.domain.model

import com.example.eplmatchcenter.BuildConfig
import com.example.eplmatchcenter.R

/**
 * Maps a club name (or team_id slug) to its bundled crest badge.
 * Badge PNGs are stored in res/drawable-nodpi/badge_*.png.
 * Matching is keyword-based so API name variations ("Brighton and Hove
 * Albion", "Wolverhampton Wanderers", "Palace", "Spurs") all resolve.
 *
 * Clubs without a bundled badge (promoted sides such as Ipswich Town) fall
 * back to the proxy's ESPN crest cache: [espnCrestUrl] serves
 * /api/football/logo/<id> — a disk-cached copy of ESPN's official crest PNG.
 */
object ClubBadges {

    private data class Rule(val keyword: String, val drawable: Int)

    // Order matters: the first keyword hit wins.
    private val rules = listOf(
        Rule("manchestercity", R.drawable.badge_manchester_city),
        Rule("mancity", R.drawable.badge_manchester_city),
        // Coventry City must be tested before the generic "city" rule.
        Rule("coventry", R.drawable.badge_coventry),
        Rule("city", R.drawable.badge_manchester_city),
        Rule("manchesterunited", R.drawable.badge_manchester_united),
        Rule("manutd", R.drawable.badge_manchester_united),
        Rule("newcastle", R.drawable.badge_newcastle_united),
        Rule("leeds", R.drawable.badge_leeds_united),
        Rule("tottenham", R.drawable.badge_tottenham_hotspur),
        Rule("spurs", R.drawable.badge_tottenham_hotspur),
        Rule("westham", R.drawable.badge_west_ham_united),
        Rule("wolverhampton", R.drawable.badge_wolverhampton_wanderers),
        Rule("wolves", R.drawable.badge_wolverhampton_wanderers),
        Rule("nottingham", R.drawable.badge_nottingham_forest),
        Rule("forest", R.drawable.badge_nottingham_forest),
        Rule("sunderland", R.drawable.badge_sunderland),
        Rule("arsenal", R.drawable.badge_arsenal),
        Rule("aston", R.drawable.badge_aston_villa),
        Rule("villa", R.drawable.badge_aston_villa),
        Rule("bournemouth", R.drawable.badge_bournemouth),
        Rule("brentford", R.drawable.badge_brentford),
        Rule("brighton", R.drawable.badge_brighton),
        Rule("chelsea", R.drawable.badge_chelsea),
        Rule("palace", R.drawable.badge_crystal_palace),
        Rule("crystal", R.drawable.badge_crystal_palace),
        Rule("everton", R.drawable.badge_everton),
        Rule("fulham", R.drawable.badge_fulham),
        Rule("liverpool", R.drawable.badge_liverpool),
    )

    fun normalize(name: String): String =
        name.lowercase().filter { it.isLetterOrDigit() }

    /** Drawable resource id for this club's crest, or null when unknown. */
    fun badgeFor(vararg nameHints: String): Int? {
        for (hint in nameHints) {
            if (hint.isBlank()) continue
            val normalized = normalize(hint)
            for (rule in rules) {
                if (normalized.contains(rule.keyword)) return rule.drawable
            }
        }
        return null
    }

    /**
     * Proxy-cached ESPN crest URL for a numeric ESPN team id, or null for
     * legacy/non-numeric ids. The proxy fetches and disk-caches the official
     * ESPN crest PNG once, so devices never hit the CDN directly.
     */
    fun espnCrestUrl(teamId: String): String? =
        teamId.takeIf { id -> id.isNotBlank() && id.all { it.isDigit() } }
            ?.let { BuildConfig.PROXY_BASE_URL + "api/football/logo/" + it }
}
