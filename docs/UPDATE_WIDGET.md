# Task: Redesign Main NextLaga Widget (Compact Bento Layout) & Add Companion Widgets (Live Standings 4×2 + Mini Countdown 2×2)

Upgrade and expand the Jetpack Glance home-screen widget suite in **NextLaga** (`id/nextlaga/app/widget/`) by:

1. **Redesigning the primary `NextLagaWidget.kt`** into a high-density, modern **Bento-style sports widget** (saving ~18dp of header space, introducing a symmetrical Hero Next-Match Bento Card, zero-height Rival Radar accents, and interactive tabs/alarm/poster actions).
2. **Adding two dedicated companion widgets**: **`NextLagaStandingsWidget` (4×2)** and **`NextLagaCountdownWidget` (2×2)**.

All widgets must read exclusively from local `CacheStore` JSON files and `SettingsRepository` (zero network fetches inside widget processes), enforce the strict `Asia/Jakarta` (WIB) timezone contract, and preserve existing `SpoilerPolicy`, `prefetchEspnBadges()`, and micro-timeline enrichment.

---

## Part 1: Redesign Primary `NextLagaWidget.kt` (Compact Bento Hierarchy + Interactive Actions)

### 1.1 Unified Single-Line Micro Header (Save ~18dp Vertical Space)

Replace the old 2-line header (wide logotype row + separate `"Updated ..."` row) with a single compact `18dp` utility bar:

- **Left Side:**
  - Compact **`NL` Monogram Badge** (`16dp × 16dp` rounded `4dp` pill in NextLaga green `#00CD5F` with bold `#0E1013` `"NL"` text) instead of the wide full-word logotype.
  - Inline muted timestamp immediately beside it: `"02:50 WIB"` (or `"28 Dec · 02:50 WIB"` when not today) in `9sp` `#6E7781` (`FontWeight.Medium`), omitting the redundant `"Updated"` word.
- **Right Side:**
  - Favorite club's live table standing chip in `10sp` tabular numbers: `"#4 · 37P"` (`#98A2A6`) across **all** size tiers (SHORT, MEDIUM, TALL).
  - Compact red **`● LIVE`** badge (`#FF5C6E`) shown only when `liveMatches.isNotEmpty()`.
  - Refresh action button (`↻`, `18dp` tap target triggering `WidgetRefreshAction`) pinned to the far right.

### 1.2 Symmetrical "Hero Bento Card" for Favorite Club's Next Match

Wrap the favorite club's next/active match in a distinct rounded container (`background = ColorProvider(Color(0xFF15191E))`, `cornerRadius = 12.dp`, `padding = 8.dp` in SHORT / `10.dp` in MEDIUM & TALL):

- **3-Column Symmetrical Alignment (Home – Center Status – Away):**
  - **Left Column (Home):** Team crest (`22dp` SHORT / `26dp` MEDIUM+) + 3-letter uppercase code (`CHE`, `11sp` Bold `#F5F8FD`).
  - **Center Column (Primary Focus):**
    - When `PRE`: Bold WIB kickoff time (`"03:00 WIB"`, `13sp` Bold `#F5F8FD`) on top, and compact date/countdown below (`"Sen, 29 Des · 2j 15m"`, `9.5sp` `#00CD5F`). If postponed/TBC, show `"Postponed"` (`#FFC65C`) or `"TBC"`.
    - When `LIVE` or `POST` (unmasked): Large tabular score (`"2 - 1"`, `16sp` Bold `#F5F8FD`) + status pill below (`"67'"` or `"HT"` in `#FF5C6E`, `"FT"` in `#98A2A6`).
    - When masked by `spoilerFreeMode`: `"LIVE · HIDDEN"` or `"FT · TAP TO REVEAL"` (`10sp` `#FFC65C`).
  - **Right Column (Away):** Team crest (`22dp` SHORT / `26dp` MEDIUM+) + 3-letter uppercase code (`IPS`, `11sp` Bold `#F5F8FD`).
- **Quick Action Micro-Bar inside Hero Card (Top Corners / Subtle Icons):**
  - **1-Tap Late-Night Kickoff Alarm (`SetKickoffAlarmAction`):** When `state == "pre"` and WIB kickoff falls between `00:00 WIB` and `06:30 WIB`, render a subtle `⏰` icon button that fires `AlarmClock.ACTION_SET_ALARM` set to **10 minutes before WIB kickoff** (`EXTRA_MESSAGE = "NextLaga: <Home> vs <Away>"`, `EXTRA_SKIP_UI = false`).
  - **1-Tap Poster Share Deep Link:** Render a subtle share glyph (`↗`) that opens `MainActivity` with `Intent` extras (`ACTION_SHARE_POSTER = true`, `EVENT_ID = event.id`) to launch `MatchdayPosterSheet` directly.
- **Integrated Micro Timeline (MEDIUM & TALL tiers):**
  - When `microTimeline` is non-empty and unmasked, render a `1dp` divider (`#1F242B`) inside the bottom of the Hero Bento Card followed by the 1-line goal/red-card summary (`9.5sp` `#00CD5F`, `maxLines = 1`, `TextOverflow.Ellipsis`).

### 1.3 Interactive View-Mode Tab Pill (`TODAY` | `UPCOMING` | `FORM`)

Add a compact segmented pill above the fixture list backed by `PreferencesGlanceStateDefinition` (`SwitchWidgetTabAction`):

- **`TODAY` (Default):** Today's WIB fixtures across followed leagues.
- **`UPCOMING`:** Next 5 upcoming fixtures for the favorite club across all competitions (showing WIB date + time, e.g., `"Rab 31 Des · 03:00"`).
- **`FORM`:** Last 5 completed results of the favorite club (`W / D / L` badge + opponent + scoreline, respecting `spoilerFreeMode`).

### 1.4 Compact Fixture Rows & Zero-Height Rival Radar Accent

- **Zero-Height Rival Radar Indicator:**
  - **Remove** the vertical `RIVAL · table radar` sub-line that steals row height.
  - Instead, indicate a Rival Radar match inline on the same `18dp` row with a **`2.5dp` vertical accent bar (`#FF5C6E`)** on the far-left edge of the row and a subtle `"RIVAL"` micro-tag (`8sp` `#FF5C6E`) next to the rival team's code.
- **Strict Column Alignment (`FixtureLine`):**
  `[Left Accent 3dp] [Home 3-Letter 34dp Right-Aligned] [Crest 15dp] [Center Score/Time 54dp Centered] [Crest 15dp] [Away 3-Letter 34dp Left-Aligned]`
  - Highlight rows involving the favorite club in `#00CD5F` bold text.
- **Concise Overflow Footer:**
  - Replace `"+N more — resize the widget taller"` with centered `9.5sp` `#6E7781` text: `"+N more matches"`.
- **Container & Recalibrated `todayRowsFor()` Budget:**
  - Root container: `#0E1013` surface, `cornerRadius = 20.dp`, outer padding `10.dp` (horizontal) × `9.dp` (vertical), `6.dp` section spacing.
  - `SHORT` (`< 180.dp`): `reserved = 72.dp` (fits 2–3 fixture rows on a 4×2 widget).
  - `MEDIUM` (`180..259.dp`) & `TALL` (`>= 260.dp`): `reserved = 120.dp` (or `134.dp` when `microTimeline` is shown), row height `18.dp`, clamped to `1..15`.

---

## Part 2: Companion Widget A — `NextLagaStandingsWidget` (4×2 Live Contextual Table)

Create `id/nextlaga/app/widget/NextLagaStandingsWidget.kt`, `NextLagaStandingsWidgetReceiver.kt`, and `res/xml/nextlaga_standings_widget_info.xml` (`minWidth = 250dp`, `minHeight = 110dp`, `targetCellWidth = 4`, `targetCellHeight = 2`, `resizeMode = "horizontal|vertical"`).

- **Interactive League Switcher (`PreferencesGlanceStateDefinition`):**
  - Store `selectedLeagueSlug` per widget instance (defaulting to the favorite club's primary league, e.g., `eng.1`).
  - Header displays: `NL` monogram + League Name (`PREMIER LEAGUE`, `UCL`, `LA LIGA`, `SERIE A`, etc.) + `<` and `>` `ActionCallback` buttons (`CycleStandingsLeagueAction`) to cycle through followed leagues directly from the home screen + `↻` refresh button.
- **5-Row Contextual Focus Window:**
  - Read cached standings for `selectedLeagueSlug` from `CacheStore`.
  - If the favorite club competes in this league, slice a **5-row window centered on the favorite club** (2 clubs above + favorite club highlighted in `#00CD5F` + 2 clubs below; clamped at table boundaries). Otherwise, show the **top 5 rows** (`#1`–`#5`). Expand up to 10–12 rows in `TALL` mode (`>= 240dp`).
- **Compact Table Row (`18dp` height):**
  `[Zone Bar 2.5dp (UCL Blue #3B82F6 / UEL Amber #F59E0B / Relegation Red #FF5C6E / Transparent)] [Rank # (18dp)] [Crest (14dp)] [3-Letter Code (34dp)] [Live Rank Delta ▲/▼] [MP (22dp)] [GD (26dp)] [PTS Bold (26dp)]`
- **Tap Behavior:** Opens `MainActivity` navigated directly to `standings` for `selectedLeagueSlug`.

---

## Part 3: Companion Widget B — `NextLagaCountdownWidget` (2×2 Compact Match Countdown & Alarm)

Create `id/nextlaga/app/widget/NextLagaCountdownWidget.kt`, `NextLagaCountdownWidgetReceiver.kt`, and `res/xml/nextlaga_countdown_widget_info.xml` (`minWidth = 110dp`, `minHeight = 110dp`, `targetCellWidth = 2`, `targetCellHeight = 2`, `resizeMode = "horizontal|vertical"`).

- **Ultra-Clean 2×2 Square Card (`#0E1013` surface, `20dp` radius, `10dp` padding):**
  - **Top Bar:** `NL` monogram + competition badge (`EPL · MW 18` or `UCL`) + **1-Tap Alarm Icon (`⏰`)** (active when kickoff is between `00:00 WIB` and `06:30 WIB` or within 24 hours).
  - **Center Matchup:** Side-by-side Home vs Away crests (`26dp`) with 3-letter codes (`CHE` vs `IPS`).
  - **Bottom Focus Block:**
    - `PRE`: Crisp WIB kickoff time (`"03:00 WIB"`, `14sp` Bold `#F5F8FD`) + countdown & last-5 form string (`"2j 15m · W-W-D-W-W"`, `9.5sp` `#00CD5F`).
    - `LIVE`: Live score (`"2 - 1"`, `16sp` Bold `#FF5C6E`) + match clock (`"67'"`).
    - `POST`: Final score (`"2 - 0"`, `15sp` Bold) or `"FT · TAP TO REVEAL"` when `spoilerFreeMode` masks a late-night result.

---

## Part 4: Unified Widget Updater & Manifest Wiring

- Update `NextLagaWidgetUpdater.kt` so `updateAll(context)` re-renders **all three widget providers** (`NextLagaWidget`, `NextLagaStandingsWidget`, and `NextLagaCountdownWidget`) after every `MatchRefreshWorker` cycle or settings update.
- Register all three `<receiver>` components in `AndroidManifest.xml` with `android.appwidget.action.APPWIDGET_UPDATE` and localized titles/descriptions in `res/values/strings.xml`.
- Strictly use valid `GlanceModifier` APIs across all widget composables and ensure all three widgets render cleanly without vertical clipping across `SHORT`, `MEDIUM`, and `TALL` responsive tiers.
