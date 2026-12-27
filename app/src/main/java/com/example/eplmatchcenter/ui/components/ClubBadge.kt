package com.example.eplmatchcenter.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.eplmatchcenter.domain.model.ClubBadges
import com.example.eplmatchcenter.domain.model.Team
import com.example.eplmatchcenter.ui.theme.AppSurfaceHigh
import com.example.eplmatchcenter.ui.theme.ChalkWhite

/**
 * A club's crest badge, resolved by keyword from the team id and name.
 * Crests are bundled PNGs in res/drawable-nodpi/badge_*.png (TheSportsDB).
 * Clubs without a bundled badge (e.g. promoted sides such as Ipswich Town)
 * load the official ESPN crest through the proxy's disk cache
 * (see [ClubBadges.espnCrestUrl]; Coil caches it on-device).
 * Falls back to an abbreviation circle when neither is available.
 */
@Composable
fun ClubBadge(
    team: Team,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val resId = ClubBadges.badgeFor(team.id, team.name)
    val espnUrl = if (resId == null) ClubBadges.espnCrestUrl(team.id) else null
    when {
        resId != null -> Image(
            painter = painterResource(resId),
            contentDescription = "${team.name} crest",
            contentScale = ContentScale.Fit,
            modifier = modifier.size(size),
        )
        espnUrl != null -> AsyncImage(
            model = espnUrl,
            contentDescription = "${team.name} crest",
            contentScale = ContentScale.Fit,
            modifier = modifier.size(size),
        )
        else -> {
            Box(
                modifier = modifier
                    .size(size)
                    .background(AppSurfaceHigh, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = team.abbreviation.ifBlank { team.name.take(3).uppercase() },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = ChalkWhite,
                    fontSize = (size.value * 0.32f).sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
