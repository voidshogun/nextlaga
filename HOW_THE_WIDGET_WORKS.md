# How the NextLaga Widget Works

The home-screen widget is the smallest surface of the app and the one that never lies: it re-renders itself from on-device caches, stamps every render with a true WIB "last updated" time, and never invents a score. This doc walks through the whole machine — placement, tiers, data pipeline, refresh triggers, and the v2 additions (micro timeline, anti-spoiler, Rival Radar).

For the wider app architecture see [HOW_IT_WORKS.md](HOW_IT_WORKS.md).

> Since v2.1 the widget suite has three providers: the primary **Match Center** widget (4x2/4x3/4x4 bento), a **Standings** widget (4x2, live contextual table) and a **Countdown** widget (2x2, next-match + 1-tap alarm). See section 12.

---

## 1. The three moving parts

```
 AndroidManifest.xml
   └─ NextLagaWidgetReceiver  (android.appwidget.provider → res/xml/nextlaga_widget_info.xml)
        └─ glanceAppWidget = NextLagaWidget()
             ├─ sizeMode = SizeMode.Responsive(250×110, 320×210, 320×280)
             └─ provideGlance(context, id)
                  └─ WidgetDataProvider.load(context)   ← reads local caches (see §3)
                       └─ provideContent { WidgetRoot(data, tier) }

 MatchRefreshWorker (WorkManager)
   └─ repository.refresh() → CacheStore JSON files
   └─ prefetchFavoriteSummary() → cache_summary_<eventId>.json
   └─ NextLagaWidgetUpdater.updateAll(context) → re-render every placed widget
```

- **`NextLagaWidget.kt`** — the Glance composable tree, the `WidgetData` snapshot type and `WidgetDataProvider` (all in one file, ~750 lines).
- **`nextlaga_widget_info.xml`** — placement metadata: `minWidth 250dp` / `minHeight 110dp`, `targetCellWidth 4 × targetCellHeight 2`, `resizeMode="horizontal|vertical"`, `initialLayout` = Glance's default loading layout. `updatePeriodMillis` is kept at the system default (30 min) as a belt-and-braces tick — the *real* refresh engine is WorkManager (§6).
- **`NextLagaWidgetReceiver`** — the system entry point. Android wakes it when the widget should (re)render; Glance calls `provideGlance`, which loads a fresh `WidgetData` snapshot *before* any UI is composed.

First placement: the system shows `glance_default_loading_layout` until the first `provideGlance` completes. If the app has never refreshed (no caches yet), the widget renders a **"Loading match data — open the app…"** body instead of an empty shell.

## 2. Three responsive tiers, one composable tree

`SizeMode.Responsive` gives Glance three concrete size templates. When a widget instance is resized, Glance re-invokes `provideGlance` for the template closest to the new size, so each tier is a *pre-measured* layout rather than a stretched one:

| Tier | Template | Chosen when `LocalSize.height` | Layout |
|---|---|---|---|
| **SHORT** | 250×110dp (4×2) | < 180dp | Header **with live table position** → one-line next match → compact fixture rows |
| **MEDIUM** | 320×210dp (4×3) | < 260dp | Header → two-line next-match block (+ micro timeline) → labelled fixture rows |
| **TALL** | 320×280dp (4×4+) | ≥ 260dp | Same as MEDIUM with a taller row budget |

Every tier always shows **both** things the widget exists for: the favorite club's next match on top, today's fixtures below it. Resizing taller never changes the content — only how much of it fits.

### The row budget

`todayRowsFor(heightDp, tier)` reserves a fixed budget for padding + header + next-match block (`80dp` SHORT, `138dp` MEDIUM/TALL) and divides the remainder by the 17dp row height, clamped to 1..15. Rows that don't fit are **never clipped silently** — the last line becomes `"+N more — resize the widget taller"`.

## 3. The data pipeline (and why the widget is fast)

`WidgetDataProvider.load()` is a **pure cache read** — no network fetch of fixtures, scores or tables happens in the widget process. That's why the widget can render instantly at any time, including right after a reboot, before the app UI ever runs (`ServiceLocator.init` is idempotent).

It assembles a `WidgetData` snapshot from the same JSON caches the app UI reads (`CacheStore`, in `filesDir/`):

| Field | Source | Used for |
|---|---|---|
| `nextMatch` | favorite-fixtures cache (a match in play is promoted to "Next") | the pinned top block |
| `todayMatches` | today cache (merged UK D-1 + D scoreboard, WIB day filter) | the fixture list |
| `liveMatches` | `todayMatches.filter { it.isLive }` | the LIVE pill in the header |
| `positionEntry` | standings cache | "CHE #4 · 37 pts" |
| `matchdayShort` | `MD (played+1)/totalRounds` per the favorite's league (cups → 38 fallback) | fallback label |
| `microTimeline` | per-match summary cache (see §7) | goal/red-card one-liner |
| `nextMatchMasked`, `spoilerFreeMode`, `revealedEventIds` | settings DataStore + per-match reveal set | anti-spoiler (§5) |
| `rivalTeamIds` | cached standings rows (see §6) | Rival Radar sub-lines |
| `lastUpdatedMillis` | max(app refresh stamp, today-cache fetch stamp) | the honest "Updated …" stamp |

The only network call the widget itself can trigger is the **crest prefetch** (§8); failures there are silent and covered by a fallback.

## 4. Rendering, piece by piece

**Header** — NextLaga logotype (left, `ContentScale.Fit`), then right-aligned: table position chip (SHORT tier only — space is tighter there), a red **LIVE** pill when any of today's matches is in play, and the **↻** refresh glyph. Below it, `Updated 28 Dec · 02:50 WIB` — the real timestamp of the last successful refresh, WIB-formatted, on every render, success or failure.

**Next match block**
- SHORT: one row — favorite crest, `H · CHE vs IPS` (home/away aware), then on the right: live score in red / `Half Time` / `LIVE · 45'+2'` / a `2d 04h 31m` countdown / the WIB kickoff line / `Postponed` (amber) / `Kick-off TBC`.
- MEDIUM/TALL: the same pairing line plus a second row with the countdown and the table position, and — the v2 flourish — the **micro timeline** in accent green under it (§7).

**Fixture lines** (`FixtureLine`) — each row is `HOM abbr — crest — center — crest — AWY abbr`, centered abbreviations pushed apart by `defaultWeight`. The center cell picks one honest value: masked `? - ?`, real score, `LIVE`, the WIB `HH:mm` kickoff, `PP` for postponed, or `vs`. Lines involving the favorite club render bold + accent green. A fixture against a table rival gets a red `RIVAL · table radar` sub-line (§6).

**Crest chain** (`WidgetBadge`) — bundled TSDB badge → proxy-cached ESPN crest from `filesDir/espn_badges/<id>.png` → abbreviation circle (`WidgetBadgeBg`, 3 letters). Same chain as the poster and the app UI, so a club looks the same everywhere.

**Tap targets** — the whole widget surface opens `MainActivity` (`actionStartActivity`); the ↻ glyph keeps its own refresh action. Glance gives child clickables precedence, so both work without conflict.

## 5. Anti-spoiler mode in the widget

The widget applies the same policy as the app's `SpoilerPolicy`, recomputed locally at render time (`nextMatchMasked` + `isRowMasked`):

- A match is masked when **anti-spoiler is on** and the match is **not yet revealed** and it **kicked off between 00:00 and 06:30 WIB** and it is **live, or finished less than 12 hours ago**.
- Masked next-match block: score replaced by `LIVE · SCORE HIDDEN` / `FT · TAP TO REVEAL`; the micro timeline is hidden entirely.
- Masked fixture lines: center cell shows `? - ?`.

Reveals are per-`gameId` in DataStore; revealing in the app unmasks the widget on its next render. Turning the toggle off clears the reveal set.

## 6. Rival Radar in the widget

At load time the provider reads the favorite league's cached standings and marks every club within **±3 points or ±2 positions** of the favorite (the same math as the app's `GetRivalRadarUseCase`, computed locally so it works offline). Today's fixtures involving those clubs get the red sub-line — so while you're watching your own match, you can see that Brighton (2 pts behind) is also playing.

## 7. The micro timeline (live match drama in one line)

While the favorite club's match is live or just finished, the widget's next-match block shows one green line like `H Palmer 23' · A Sarr 67' · 🟥 81'` — goals, own goals and red cards with minutes and team side.

The flow that feeds it:

1. `MatchRefreshWorker.doWork()` runs a normal refresh.
2. `prefetchFavoriteSummary()` finds the favorite's **live** match in the today caches, strips the `espn-` prefix and calls `repository.matchSummary(eventId, league, force = true)` — bypassing the summary cache so key events are current (the proxy serves the summary with a 45 s live TTL upstream).
3. The summary lands in `cache_summary_<eventId>.json`; `WidgetDataProvider.load()` maps its `keyEvents` through `microTimeline(homeId, awayId)`.
4. The widget re-renders — the timeline arrives with the same refresh that moved the score.

This is deliberately **enrichment only**: if the summary fetch fails, the refresh still succeeds and the widget simply omits the line.

## 8. Crest prefetch (why promoted clubs still get real crests)

Clubs without a bundled badge (newly promoted sides, cup opponents) get their ESPN crest through the proxy's disk-cached logo route (`GET /api/football/logo/<id>`). `prefetchEspnBadges` collects the distinct clubs appearing in the next match, today's fixtures and the standings row, and downloads the missing ones in parallel on `Dispatchers.IO` into `filesDir/espn_badges/<id>.png`. Files under 1 KB are treated as corrupt and deleted. Failures are swallowed — the abbreviation circle covers any crest that never arrives, and the next refresh retries the download.

## 9. Refresh triggers, end to end

| Trigger | Path | Policy |
|---|---|---|
| Periodic background | `MatchRefreshWorker.ensureScheduled` — 15 min periodic, network-constrained, exponential backoff | `KEEP` — enqueued once at app start, never duplicated |
| Widget ↻ tap | `WidgetRefreshAction.onAction` → `enqueueOneTime` | `REPLACE` — collapses taps into one pending refresh |
| App launch / pull-refresh | `enqueueOneTime` | same worker |
| System tick | `updatePeriodMillis` (30 min) | belt-and-braces; OS may batch/defer |

Every refresh attempt ends with `NextLagaWidgetUpdater.updateAll()` — **success or failure** — so the widget always re-renders from the freshest cache and the "Updated" stamp always tells the truth. Failed network refreshes return `Result.retry()` with backoff; Android may defer background work (Doze/App Standby), which is exactly why the widget shows a timestamp instead of promising a schedule.

During a live matchday the proxies' adaptive TTLs (30 s while matches are in play) mean each periodic tick can genuinely move the scores; when nothing is live the caches idle at 15 min, so the widget mostly just re-renders unchanged data — cheap and battery-friendly.

## 10. Theme

The widget palette is hardcoded to the app's "Quiet Modern" look so it renders identically on every launcher: `#0E1013` surface, `#F5F8FD` chalk text, `#98A2A6` secondary, `#00CD5F` NextLaga green accent, `#FF5C6E` live red, `#FFC65C` warning amber, `#1B2127` crest-fallback circles — with an 18dp corner radius and 14dp inner padding.

## 11. Files

| File | Role |
|---|---|
| `widget/NextLagaWidget.kt` | Glance widget, tiers, `WidgetData`, `WidgetDataProvider`, crest prefetch |
| `widget/NextLagaWidgetUpdater.kt` | `updateAll()` — re-render every placed instance |
| `worker/MatchRefreshWorker.kt` | periodic + one-time refresh, summary prefetch, widget update |
| `res/xml/nextlaga_widget_info.xml` | placement metadata, resize modes, description |
| `data/local/CacheStore.kt` | the JSON caches the widget reads (today/standings/summary/…) |
| `res/drawable-nodpi/badge_*.png` | bundled club crests (first link of the crest chain) |

## 12. The v2.1 widget suite: standings + countdown

Since v2.1 the updater re-renders **three** providers after every refresh cycle. Both companions follow the same contract as the primary widget: cache-only reads, WIB everywhere, and per-instance state in `PreferencesGlanceStateDefinition`.

### NextLagaStandingsWidget (4x2)

- **League cycle:** the header shows the NL monogram, the league label, and `<` / `>` buttons backed by `CycleStandingsLeagueAction`. The selected league slug is stored per widget instance (`stringPreferencesKey("standings_league")`, defaulting to the favorite club's league), and every followed league's cached table is pre-loaded into the snapshot so cycling works offline.
- **Contextual window:** if the favorite club is in the selected table, the 5-row window is centered on it (2 above, the favorite highlighted in green, 2 below, clamped at the table edges); otherwise rows 1-5. At >= 240dp height the window widens to 10 rows.
- **Live rank delta:** cached live matches with scores add +3/+1 projected points, the table is re-sorted locally, and `current rank - projected rank` becomes a green `▲` (climbing) or red `▼` (falling) arrow - no network in the widget process.
- **Zone bars:** each row's 2.5dp left accent maps the provider's qualification text: Champions -> UCL blue `#3B82F6`, Europa -> amber `#F59E0B`, Relegation -> red `#FF5C6E`, else transparent.
- **Tap** opens MainActivity straight to the Table screen with the selected league pre-selected (`EXTRA_STANDINGS_LEAGUE`).

### NextLagaCountdownWidget (2x2)

- One card for the favorite club's next match: NL monogram + competition badge (`EPL · MW 18`; cups show the short code only), home/away crests with a `vs` between, and a bottom focus block that follows the match state - pre (`HH:mm WIB` + `2j 15m · W-W-D-W-W`), live (score in live red + clock), finished (final score), postponed, or the anti-spoiler states (`LIVE · HIDDEN` / `FT · TAP TO REVEAL`).
- The `⏰` button appears when kickoff sits in the late-night WIB window (00:00-06:30) or within 24 hours; it pre-fills the system alarm 10 minutes before kickoff via `AlarmClock.ACTION_SET_ALARM` (needs `com.android.alarm.permission.SET_ALARM`).
- Tapping anywhere opens the app. Crests go through the same bundled-badge -> proxy-cache -> abbreviation-circle chain as the primary widget.
