package com.example.eplmatchcenter.domain.time

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Mandatory timezone contract of the app: every date and time shown to the
 * user is rendered in Asia/Jakarta (WIB, UTC+7). Kickoff instants arrive from
 * the API in UTC ("2026-10-24T14:00:00Z"); converting the instant through
 * this zone handles the offset correctly, and WIB has no daylight saving.
 * "Today" for fixture selection is a WIB calendar day, never UTC or UK time.
 */
object WibClock {

    val ZONE: ZoneId = ZoneId.of("Asia/Jakarta")

    private val KICKOFF_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("EEE d MMM · HH:mm", Locale.ENGLISH)

    private val DAY_HEADING_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("EEEE, d MMM yyyy", Locale.ENGLISH)

    private val WIB_DATE_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

    private val LAST_UPDATED_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d MMM · HH:mm", Locale.ENGLISH)

    private const val MINUTES_PER_DAY = 24 * 60L

    fun now(): Instant = Instant.now()

    /** Today's calendar date in WIB. */
    fun wibToday(): LocalDate = LocalDate.now(ZONE)

    /** The WIB calendar date of an instant (e.g. a kickoff). */
    fun wibDate(instant: Instant): LocalDate = instant.atZone(ZONE).toLocalDate()

    fun parseKickoffUtc(iso: String?): Instant? {
        if (iso.isNullOrBlank()) return null
        return runCatching { Instant.parse(iso) }.getOrNull()
    }

    /** e.g. "Sat 26 Dec · 19:30 WIB" — always suffixed with the WIB label. */
    fun formatKickoff(instant: Instant): String =
        instant.atZone(ZONE).format(KICKOFF_FORMAT) + " WIB"

    /** e.g. "Saturday, 26 December 2026 (WIB)" for fixture-day headings. */
    fun formatDayHeading(date: LocalDate): String =
        date.format(DAY_HEADING_FORMAT) + " (WIB)"

    /** e.g. "Sat 27 Dec" — the WIB date of an instant, for multi-day lists. */
    fun formatWibDate(instant: Instant): String =
        instant.atZone(ZONE).format(WIB_DATE_FORMAT)

    /** e.g. "26 Dec · 19:05 WIB" for "last updated" stamps. */
    fun formatLastUpdated(millis: Long): String =
        Instant.ofEpochMilli(millis).atZone(ZONE).format(LAST_UPDATED_FORMAT) + " WIB"

    /**
     * Countdown to a kickoff, in whole days / hours / minutes, computed from
     * the actual kickoff instant (never from a display string). Returns null
     * once the kickoff has passed.
     */
    fun countdownTo(target: Instant, from: Instant = now()): Triple<Long, Long, Long>? {
        val totalMinutes = java.time.Duration.between(from, target).toMinutes()
        if (totalMinutes <= 0) return null
        val days = totalMinutes / MINUTES_PER_DAY
        val hours = (totalMinutes % MINUTES_PER_DAY) / 60
        val minutes = totalMinutes % 60
        return Triple(days, hours, minutes)
    }
}
