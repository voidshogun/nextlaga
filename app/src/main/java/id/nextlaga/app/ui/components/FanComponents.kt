package id.nextlaga.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.nextlaga.app.domain.model.League
import id.nextlaga.app.domain.model.Leagues
import id.nextlaga.app.domain.model.Momentum
import id.nextlaga.app.domain.model.RivalTag
import id.nextlaga.app.ui.theme.BrandAccent
import id.nextlaga.app.ui.theme.LiveRed
import id.nextlaga.app.ui.theme.MutedText
import id.nextlaga.app.ui.theme.WarningAmber

/**
 * Horizontal league filter pills for Fixtures/Standings:
 * "All My Leagues" + one pill per competition in the registry.
 */
@Composable
fun LeagueSwitcherBar(
    selectedLeagueId: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LeaguePill(
            label = "All My Leagues",
            selected = selectedLeagueId == null,
            onClick = { onSelect(null) },
        )
        Leagues.ALL.forEach { league ->
            LeaguePill(
                label = league.shortCode,
                selected = selectedLeagueId == league.id,
                onClick = { onSelect(league.id) },
            )
        }
    }
}

@Composable
private fun LeaguePill(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        modifier = Modifier,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
        )
    }
}

/** Small uppercase competition tag on multi-league match rows. */
@Composable
fun LeagueChip(league: League?, modifier: Modifier = Modifier) {
    if (league == null) return
    Text(
        text = league.shortCode,
        style = MaterialTheme.typography.labelSmall,
        color = MutedText,
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/**
 * Last-5 form dots: green W, gray D, red L — oldest first, left to right.
 */
@Composable
fun FormDots(form: String?, modifier: Modifier = Modifier, dotSize: Int = 6) {
    if (form.isNullOrBlank()) return
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        form.takeLast(5).forEach { c ->
            val color = when (c) {
                'W' -> BrandAccent
                'L' -> LiveRed
                'D' -> MutedText.copy(alpha = 0.55f)
                else -> return@forEach
            }
            Box(
                modifier = Modifier
                    .size(dotSize.dp)
                    .background(color, CircleShape),
            )
        }
    }
}

/**
 * Momentum pill. Full variant (default): the proxy label uppercased, e.g.
 * "ON FIRE (4W)". Compact variant (standings table): a single-line emoji
 * chip — 🔥 4W / 🧱 3CS / 📉 3L / ✓ 5 — that never wraps in the tight row.
 */
@Composable
fun MomentumBadge(
    momentum: Momentum?,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    if (momentum == null || momentum.code == "FORM") return
    val (container, content) = when (momentum.code) {
        "ON_FIRE" -> BrandAccent.copy(alpha = 0.14f) to BrandAccent
        "SOLID_WALL" -> BrandAccent.copy(alpha = 0.10f) to BrandAccent
        "SLUMP" -> LiveRed.copy(alpha = 0.12f) to LiveRed
        "UNBEATEN" -> WarningAmber.copy(alpha = 0.14f) to WarningAmber
        else -> MaterialTheme.colorScheme.surface to MutedText
    }
    val streak = Regex("\\d+").find(momentum.label)?.value.orEmpty()
    val text = if (compact) {
        when (momentum.code) {
            "ON_FIRE" -> if (streak.isNotEmpty()) "🔥 ${streak}W" else "🔥"
            "SOLID_WALL" -> if (streak.isNotEmpty()) "🧱 ${streak}CS" else "🧱"
            "SLUMP" -> if (streak.isNotEmpty()) "📉 ${streak}L" else "📉"
            "UNBEATEN" -> if (streak.isNotEmpty()) "✓ $streak" else "✓"
            else -> momentum.label.uppercase()
        }
    } else {
        momentum.label.uppercase()
    }
    Text(
        text = text,
        style = if (compact) {
            MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp)
        } else {
            MaterialTheme.typography.labelSmall
        },
        color = content,
        maxLines = 1,
        softWrap = false,
        modifier = modifier
            .background(container, RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** RIVAL badge on qualifying matches (Rival Radar feature). */
@Composable
fun RivalBadge(modifier: Modifier = Modifier) {
    Text(
        text = "RIVAL",
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        color = LiveRed,
        modifier = modifier
            .background(LiveRed.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/**
 * Live table shift pill: "Live Table: #4 → #5" while a live score is moving
 * the favorite club's position.
 */
@Composable
fun ProjectedRankPill(tag: RivalTag, modifier: Modifier = Modifier) {
    val projected = tag.projectedRank ?: return
    val delta = tag.rankDelta ?: 0
    if (delta == 0) return
    val arrow = if (delta > 0) "↓" else "↑"
    Text(
        text = "Live Table: #${tag.projectedRank - delta} $arrow #$projected",
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = if (delta > 0) LiveRed else BrandAccent,
        modifier = modifier
            .background(
                (if (delta > 0) LiveRed else BrandAccent).copy(alpha = 0.12f),
                RoundedCornerShape(50),
            )
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** Rival impact note: "2 pts behind Chelsea" on rival fixture rows. */
@Composable
fun RivalImpactNote(tag: RivalTag, modifier: Modifier = Modifier) {
    val note = when {
        tag.deltaPoints == 0 -> "Level on points with your club"
        tag.deltaPoints < 0 -> "${-tag.deltaPoints} pt behind your club"
        else -> "${tag.deltaPoints} pt above your club"
    }
    Text(
        text = note,
        style = MaterialTheme.typography.labelSmall,
        color = MutedText,
        modifier = modifier,
    )
}

/** Masked score placeholder for anti-spoiler mode. */
fun maskedScore(): String = "? - ?"

/** Spoiler-friendly status label when masked: "FT · TAP TO REVEAL" etc. */
fun spoilerStatusLabel(isFinished: Boolean, isLive: Boolean): String = when {
    isFinished -> "FT · TAP TO REVEAL"
    isLive -> "LIVE · SCORE HIDDEN"
    else -> "TAP TO REVEAL"
}
