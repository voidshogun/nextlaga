# NextLaga

A production-quality Android app + home-screen widget for football fans across **14 competitions** (Premier League, LaLiga, Serie A, Bundesliga, Ligue 1, Eredivisie, Primeira Liga, UEFA Champions League, Europa League, Conference League, World Cup, FA Cup, Carabao Cup, Copa del Rey), built with Kotlin, Jetpack Compose (Material 3), Jetpack Glance, Retrofit, Preferences DataStore and WorkManager.

All times shown anywhere in the app or widget are **Asia/Jakarta (WIB, UTC+7)**.

## Features

- **14 competitions, 1 favorite** — follow any number of the 14 competitions: the big five European leagues, Eredivisie and Primeira Liga, the three UEFA cup competitions, the World Cup, and the FA Cup / Carabao Cup / Copa del Rey. Pick a favorite club in **My Club**; fixtures, live scores, countdowns, standings and the widget all follow it, while the app aggregates today's matches across every league you follow.
- **Today's fixtures** — selected by the WIB calendar day (the proxy merges the exact UK-date window; kickoffs are filtered by their WIB date).
- **Favorite club fixtures** — next match (a match in play right now is promoted to "Next"), upcoming fixtures with WIB date labels and recent results; favorite matches are highlighted everywhere. Default favorite: **Chelsea**.
- **Live scores** — real live scores and clocks straight from ESPN (live / half-time / finished / postponed / cancelled / suspended / delayed). The app never fabricates data; when the network is unavailable it renders the last cached snapshot with its true timestamp.
- **Matchday** — "Matchday 17 of 38" derived from the favorite club's gamesPlayed and the league's season length (38 or 34 rounds).
- **Next match countdown** — days / hours / minutes computed from the actual kickoff instant (UTC), displayed in WIB; postponed matches show "kick-off TBC" instead of a wrong countdown.
- **Standings v2** — full league tables with cup group stages, per-team form dots (W/D/L), momentum badges (ON_FIRE / SOLID_WALL / SLUMP / UNBEATEN) and colored qualification zones; manual refresh bypasses the proxy cache so the table is live on matchdays.
- **Full season schedule** — every league's complete season grouped into matchweek/round tabs with a "CURRENT" marker and auto-scroll, plus per-club cross-competition schedules (league + cups).
- **Rival Radar** — matches against teams within ±3 points or ±2 table places of your club get a red RIVAL pill; live matches project the table (win = +3, draw = +1) and show "Live Table: #4 ↓ #5".
- **Anti-spoiler mode** — scores for late-night matches (kick-offs 00:00–06:30 WIB) stay hidden as "? - ?" with "FT · TAP TO REVEAL" until you tap to reveal, per match.
- **1-tap matchday poster** — renders the next match as a 1080×1350 PNG share card (crests, WIB kickoff, venue, NextLaga watermark) and opens the Android share sheet via FileProvider.
- **Match detail sheet + micro timeline** — tap any fixture for key events (goals, cards, own goals with minutes) and last-5 head-to-head; the widget's next-match block shows the same feed as a live micro timeline.
- **Home-screen widget (Jetpack Glance)** — three responsive tiers in the NextLaga green-on-charcoal design: **4×2** (favorite next match + as many of today's fixtures as fit), **4×3** (two-line next-match block + labeled fixtures), **4×4+** (all of today's fixtures, with a "+N more — resize taller" note only when they truly can't fit). Tap anywhere to open the app, ↻ to force a refresh.
- **Background sync (WorkManager)** — periodic refresh every ≥15 min (network-constrained, exponential backoff), manual refresh from the app and widget, refresh on app launch. Android may defer background jobs; the widget always shows the true last-updated time.
- **Offline fallback** — the latest successful responses are cached on disk and rendered with a clear timestamp when the network is unavailable.
- **Connection status screen** — per-endpoint results and HTTP codes against the proxy.

## Setup

### 1. Requirements

- Android Studio (Ladybug or newer) with Android SDK Platform 35
- JDK 17+ (Android Studio's embedded JDK works)

### 2. Data source (`.env`)

All data comes from the self-hosted caching proxy in front of ESPN's public soccer API — **no API key is needed**. Copy `.env.example` to `.env` in the project root and point it at the proxy:

   ```
   # production
   PROXY_BASE_URL=https://nextlaga.belanga.dev/
   # emulator against a proxy running on the host machine
   PROXY_BASE_URL=http://10.0.2.2:3000/
   ```

The proxy URL is injected at build time into `BuildConfig`; the `.env` file is git-ignored.

### 3. Build

```bash
# from the project root
./gradlew assembleDebug          # debug APK
./gradlew assembleRelease        # release APK (see signing below)
```

Or open the project in Android Studio and press Run.

APK output: `app/build/outputs/apk/debug/app-debug.apk` and `app/build/outputs/apk/release/app-release-unsigned.apk`.

### 4. Release signing

A self-signed keystore is set up via the git-ignored `keystore.properties` in the project root:

```
storeFile=epl-release.keystore
storePassword=<your password>
keyAlias=epl
keyPassword=<your password>
```

With that file present, `./gradlew assembleRelease` produces **`app-release.apk`** — a signed, directly installable APK (verified with `apksigner verify`). To create a fresh keystore:

```bash
keytool -genkeypair -v -keystore epl-release.keystore -alias epl \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=EPL Match Center"
```

Alternatively, sign via environment variables (`EPL_UPLOAD_STORE_FILE`, `EPL_UPLOAD_STORE_PASSWORD`, `EPL_UPLOAD_KEY_ALIAS`, `EPL_UPLOAD_KEY_PASSWORD`) — the build falls back to them when `keystore.properties` is absent. Unsigned output (`app-release-unsigned.apk`) is only produced when neither is configured; unsigned APKs cannot be installed directly.

## Project structure

```
app/src/main/java/id/nextlaga/app/
  data/
    api/         Retrofit service, ESPN DTOs, tolerant Gson setup
    repository/  Single source of truth: refresh orchestration, TTL cache, coalescing
    preferences/ DataStore: followed leagues & clubs, favorite club, spoiler reveals, last refresh state
    local/       Persistent JSON caches (offline fallback + widget source)
  domain/
    model/       Match, MatchStatus, StandingsEntry, snapshots + mappers
    time/        WibClock — the mandatory Asia/Jakarta time contract
    usecase/     Today fixtures, favorite fixtures, standings, clubs, refresh
  ui/
    dashboard/ fixtures/ standings/ favorite/ settings/ status/ components/ theme/
  widget/        Glance widget, receiver, refresh action, data provider
  worker/        WorkManager periodic + one-time refresh
  di/            Manual service locator
```

```
proxy/                    Express.js caching proxy (Node ESM, package nextlaga-proxy)
  server.js               legacy /api/epl + /api/football routes + v2 /api/{league} routes
  src/leagues.js          14-league registry, categories, season windows
  src/espnClient.js       host failover, month-chunk scoreboards, matchweeks, summaries, H2H
  src/cacheManager.js     two-tier cache (memory + disk JSON), adaptive TTLs
  src/analytics.js        rivals, projected standings, form/momentum
```

## API notes (ESPN via caching proxy)

- **Leagues:** 14 slugs — `eng.1`, `esp.1`, `ita.1`, `ger.1`, `fra.1`, `ned.1`, `por.1` (top Europe), `uefa.champions`, `uefa.europa`, `uefa.europa.conf`, `fifa.world` (continental), `eng.fa`, `eng.league_cup`, `esp.copa_del_rey` (domestic cups). v2 routes carry the league in the path: `/api/{league}/schedule/full`, `/api/{league}/standings`, `/api/{league}/team/{teamId}/full`, `/api/{league}/match/{eventId}/summary`, plus `/api/multi/today?leagues=a,b,c`, `/api/leagues` (catalog with season years + crests) and `/api/{league}/analytics/rivals`. Legacy `/api/epl/*` and `/api/football/*` (`?league=`) routes remain untouched for shipped v1.2.1 installs.
- **Live tables:** manual refreshes append `&fresh=1` so the proxy bypasses its cache; the team-schedule cache drops to 60 s during a matchday window so in-play matches reach the season schedule.

- The app fetches everything through the self-hosted **Express.js caching proxy** (`proxy/`), which fronts **ESPN's public soccer endpoints** — no API keys, no plans, real-time live scores and match clocks. See `docs/ESPN_MIGRATION.md` and `HOW_IT_WORKS.md`.
- Proxy internals: ESPN soccer scoreboards reject date ranges, so season-wide pulls are built from month chunks (`dates=YYYYMM`); league matchweeks are reconstructed chronologically and cup rounds come from the event's season slug. Two-tier cache (memory + disk JSON) with adaptive TTLs — 30 s live / 15 min idle today feeds, 45 s live match summaries (6 h pre / 24 h post), 30 min standings, 12 h full schedules with 30 min background revalidation; stale disk cache is served when upstream fails.
- Team ids are ESPN's numeric ids (Chelsea `363`, Arsenal `359`, Liverpool `364`, Man City `382`, Man United `360`, Tottenham `367`). A v1 `soccer-*` slug saved in DataStore is migrated on read.
- Standings rows are pre-flattened by the proxy (ESPN stats: `points` = league points, `pointsFor`/`pointsAgainst` = goals, `pointDifferential` = GD).

## Widget install

Long-press the home screen → Widgets → *NextLaga* → drag to a **4×2** slot. The compact layout (next match, countdown, position) is tuned for that wide-short shape. Resize it taller and the layout adapts automatically: **4×3** adds today's fixtures below the next match, and from **4×4** upward the full fixture list for the WIB day is shown (overflow shows "+N more — resize the widget taller" instead of clipping).

For the internals — tiers, data pipeline, refresh triggers, micro timeline, anti-spoiler and Rival Radar in the widget — see [HOW_THE_WIDGET_WORKS.md](HOW_THE_WIDGET_WORKS.md).

## Notes

- The periodic worker interval is the Android minimum (15 minutes); exact execution can be deferred by the OS (Doze/App Standby). Manual refresh is always instant.
- The app never fabricates scores: live matches show LIVE status with real clocks from ESPN, unknown stays unknown, and the last cached snapshot is always timestamped.

## Design & club badges

- "Quiet Modern" theme (Swiss-minimal direction on an OLED dark base, blended with Chelsea identity): deep neutral navy surfaces with tonal-only hierarchy (no gradients or card borders), chalk text, one Chelsea blue accent, live red / warning amber status colors, SemiBold titles, consistent corner radii (8–24dp).
- The home-screen widget mirrors the same flat language: one surface, accent text countdown, no chip boxes.
- Every club has its crest badge, shown on the dashboard hero card, fixture rows, league table, club picker and the widget (with an abbreviation fallback for any club without a bundled crest).
- Crests are transparent PNGs from [TheSportsDB](https://www.thesportsdb.com) (free test key), bundled in `app/src/main/res/drawable-nodpi/badge_*.png` and resolved at runtime by keyword via `ClubBadges.badgeFor()` — API name variants ("Spurs", "Wolves", "Coventry City") all map correctly.
