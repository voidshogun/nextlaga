package id.nextlaga.app.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import id.nextlaga.app.R
import id.nextlaga.app.domain.model.ClubBadges
import id.nextlaga.app.domain.model.Leagues
import id.nextlaga.app.domain.model.Match
import id.nextlaga.app.domain.model.MatchStatus
import id.nextlaga.app.domain.time.WibClock
import id.nextlaga.app.ui.theme.AppSurface
import id.nextlaga.app.ui.theme.BrandAccent
import id.nextlaga.app.ui.theme.ChalkWhite
import id.nextlaga.app.ui.theme.MutedText
import java.io.File
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 1-Tap Matchday Poster: a shareable 4:5 (1080×1350) story card for any
 * fixture — league + round, crests, exact WIB kickoff in Indonesian
 * ("MINGGU, 27 DES · 03:00 WIB"), venue and the NextLaga watermark. Rendered
 * to PNG in cacheDir/shared_posters/ and shared via FileProvider
 * (WhatsApp / IG Story / …).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MatchdayPosterSheet(
    match: Match,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "Matchday Card",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Share this fixture as a story card.",
                style = MaterialTheme.typography.bodySmall,
                color = MutedText,
            )
            Spacer(Modifier.height(14.dp))

            PosterPreview(match)

            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    runCatching {
                        val file = exportPosterPng(context, match)
                        sharePoster(context, file)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Share Matchday Card")
            }
            Spacer(Modifier.height(30.dp))
        }
    }
}

/** Compose preview of exactly what gets exported (same copy, WIB formats). */
@Composable
private fun PosterPreview(match: Match) {
    val league = Leagues.byId(match.leagueSlug)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(4f / 5f)
            .clip(RoundedCornerShape(18.dp))
            .background(AppSurface)
            .padding(22.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Text(
                text = listOf(league.label.uppercase(), match.leagueRound?.uppercase()).joinNotNull(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = BrandAccent,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            PosterTeam(match.homeTeam.name, match.homeTeam.id, 72.dp, Modifier.weight(1f))
            Text(
                text = "VS",
                style = MaterialTheme.typography.titleLarge,
                color = MutedText,
            )
            PosterTeam(match.awayTeam.name, match.awayTeam.id, 72.dp, Modifier.weight(1f))
        }
        Column {
            match.kickoffUtc?.let {
                Text(
                    text = posterKickoffIndonesian(it),
                    style = MaterialTheme.typography.titleMedium,
                    color = ChalkWhite,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            match.venueName?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedText,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(14.dp))
            Image(
                painter = painterResource(R.drawable.nextlaga_logotype),
                contentDescription = "NextLaga",
                modifier = Modifier.height(20.dp),
            )
        }
    }
}

@Composable
private fun PosterTeam(name: String, teamId: String, size: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    val resId = ClubBadges.badgeFor(teamId, name)
    val espnUrl = if (resId == null) ClubBadges.espnCrestUrl(teamId) else null
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            resId != null -> Image(
                painter = painterResource(resId),
                contentDescription = "$name crest",
                contentScale = ContentScale.Fit,
                modifier = Modifier.height(size),
            )
            espnUrl != null -> AsyncImage(
                model = espnUrl,
                contentDescription = "$name crest",
                contentScale = ContentScale.Fit,
                modifier = Modifier.height(size),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.titleSmall,
            color = ChalkWhite,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

private fun List<String?>.joinNotNull(sep: String): String = filterNotNull().joinToString(sep)

/** "MINGGU, 27 DES · 03:00 WIB" — Indonesian, uppercase, strict WIB. */
fun posterKickoffIndonesian(instant: java.time.Instant): String =
    DateTimeFormatter.ofPattern("EEEE, d MMM · HH:mm 'WIB'", Locale("id"))
        .withZone(ZoneId.of("Asia/Jakarta"))
        .format(instant)
        .uppercase(Locale("id"))

// ------------------------------ PNG export ---------------------------------

private const val POSTER_W = 1080
private const val POSTER_H = 1350

/** Renders the poster to PNG in cacheDir/shared_posters/ and returns the file. */
private fun exportPosterPng(context: Context, match: Match): File {
    val bmp = Bitmap.createBitmap(POSTER_W, POSTER_H, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    // Background
    paint.color = 0xFF0E1013.toInt()
    canvas.drawRect(0f, 0f, POSTER_W.toFloat(), POSTER_H.toFloat(), paint)

    // League + round eyebrow
    val league = Leagues.byId(match.leagueSlug)
    paint.color = BrandAccent.toArgb()
    paint.textSize = 40f
    paint.typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
    paint.textAlign = Paint.Align.CENTER
    canvas.drawText(
        listOfNotNull(league.label.uppercase(), match.leagueRound?.uppercase()).joinToString(" · "),
        POSTER_W / 2f, 150f, paint,
    )

    // Crests (bundled badge → proxy-cached ESPN crest → abbreviation circle)
    val homeBmp = crestBitmap(context, match.homeTeam.id, match.homeTeam.name)
    val awayBmp = crestBitmap(context, match.awayTeam.id, match.awayTeam.name)
    val crestTop = 320f
    val crestSize = 300f
    homeBmp?.let { canvas.drawBitmap(it, null, RectF(120f, crestTop, 120f + crestSize, crestTop + crestSize), paint) }
    awayBmp?.let { canvas.drawBitmap(it, null, RectF(POSTER_W - 120f - crestSize, crestTop, POSTER_W - 120f, crestTop + crestSize), paint) }
    if (homeBmp == null) abbreviationCircle(canvas, 120f + crestSize / 2, crestTop + crestSize / 2, match.homeTeam.name, paint)
    if (awayBmp == null) abbreviationCircle(canvas, POSTER_W - 120f - crestSize / 2, crestTop + crestSize / 2, match.awayTeam.name, paint)

    // Team names
    paint.color = ChalkWhite.toArgb()
    paint.textSize = 58f
    paint.typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
    val nameY = crestTop + crestSize + 120f
    canvas.drawText(ellipsize(paint, match.homeTeam.name, 460f), 120f + crestSize / 2f, nameY, paint)
    canvas.drawText(ellipsize(paint, match.awayTeam.name, 460f), POSTER_W - 120f - crestSize / 2f, nameY, paint)

    // VS
    paint.color = MutedText.toArgb()
    paint.textSize = 64f
    canvas.drawText("VS", POSTER_W / 2f, crestTop + crestSize / 2 + 20f, paint)

    // Kickoff (Indonesian WIB) + venue
    paint.color = ChalkWhite.toArgb()
    paint.textSize = 56f
    match.kickoffUtc?.let {
        canvas.drawText(posterKickoffIndonesian(it), POSTER_W / 2f, 990f, paint)
    }
    paint.color = MutedText.toArgb()
    paint.textSize = 40f
    match.venueName?.let {
        canvas.drawText(ellipsize(paint, it, 900f), POSTER_W / 2f, 1050f, paint)
    }

    // NextLaga watermark (official logotype webp)
    runCatching {
        val logo = BitmapFactory.decodeResource(context.resources, R.drawable.nextlaga_logotype)
        logo?.let {
            val w = 460f
            val h = w * it.height / it.width
            canvas.drawBitmap(it, null, RectF((POSTER_W - w) / 2f, POSTER_H - h - 120f, (POSTER_W + w) / 2f, POSTER_H - 120f), paint)
        }
    }

    val dir = File(context.cacheDir, "shared_posters")
    if (!dir.exists()) dir.mkdirs()
    val file = File(dir, "matchday_${match.gameId.replace(Regex("\\D"), "")}.png")
    file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    bmp.recycle()
    return file
}

/** Bundled badge → proxy-cached ESPN crest file → null. */
private fun crestBitmap(context: Context, teamId: String, name: String): Bitmap? {
    ClubBadges.badgeFor(teamId, name)?.let { resId ->
        return androidx.core.content.ContextCompat.getDrawable(context, resId)?.toBitmap()
    }
    if (teamId.matches(Regex("\\d+"))) {
        val file = File(File(context.filesDir, "espn_badges"), "$teamId.png")
        if (file.exists() && file.length() > 1_000L) {
            return BitmapFactory.decodeFile(file.absolutePath)
        }
    }
    return null
}

private fun abbreviationCircle(canvas: Canvas, cx: Float, cy: Float, name: String, paint: Paint) {
    paint.color = 0xFF1B2127.toInt()
    canvas.drawCircle(cx, cy, 150f, paint)
    paint.color = MutedText.toArgb()
    paint.textSize = 96f
    paint.textAlign = Paint.Align.CENTER
    canvas.drawText(name.take(3).uppercase(), cx, cy + 34f, paint)
}

private fun ellipsize(paint: Paint, text: String, maxWidth: Float): String {
    if (paint.measureText(text) <= maxWidth) return text
    var t = text
    while (t.isNotEmpty() && paint.measureText("$t…") > maxWidth) t = t.dropLast(1)
    return "$t…"
}

private fun sharePoster(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share Matchday Card"))
}
