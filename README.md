# NextLaga

A production-quality Android app + home-screen widget for football fans across six leagues (Premier League, LaLiga, Serie A, Bundesliga, Ligue 1, Eredivisie, Indonesian Super League), built with Kotlin, Jetpack Compose (Material 3), Jetpack Glance, Retrofit, Preferences DataStore and WorkManager.

All times shown anywhere in the app or widget are **Asia/Jakarta (WIB, UTC+7)**.

## Features

- **6 leagues** — Premier League, Spanish LaLiga, Italian Serie A, German Bundesliga, French Ligue 1, Dutch Eredivisie and the Indonesian Super League. Pick a favorite club from any of them in **My Club**; fixtures, live scores, countdowns, standings and the widget all follow that club's league.
- **Today's fixtures** — selected by the WIB calendar day (the proxy merges the exact UK-date window; kickoffs are filtered by their WIB date).
- **Favorite club fixtures** — next match (a match in play right now is promoted to "Next"), upcoming fixtures with WIB date labels and recent results; favorite matches are highlighted everywhere. Default favorite: **Chelsea**.
- **Live scores** — real live scores and clocks straight from ESPN (live / half-time / finished / postponed / cancelled / suspended / delayed). The app never fabricates data; when the network is unavailable it renders the last cached snapshot with its true timestamp.
- **Matchday** — "Matchday 17 of 38" derived from the favorite club's gamesPlayed and the league's season length (38 or 34 rounds).
- **Next match countdown** — days / hours / minutes computed from the actual kickoff instant (UTC), displayed in WIB; postponed matches show "kick-off TBC" instead of a wrong countdown.
- **Standings** — the favorite club's league table with position focus, points, W/D/L, goal difference and qualification notes; manual refresh bypasses the proxy cache so the table is live on matchdays.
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
app/src/main/java/com/example/eplmatchcenter/
  data/
    api/         Retrofit service, validated API-Ninjas DTOs, tolerant Gson setup
    repository/  Single source of truth: refresh orchestration, TTL cache, coalescing
    preferences/ DataStore: API key, favorite club, last refresh state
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

## API notes (ESPN via caching proxy)

- **Leagues:** every route accepts `?league=<slug>` — `eng.1` (Premier League), `esp.1` (LaLiga), `ita.1` (Serie A), `ger.1` (Bundesliga), `fra.1` (Ligue 1), `ned.1` (Eredivisie), `idn.1` (Indonesian Super League). The app always sends the favorite club's league.
- **Live tables:** manual refreshes append `&fresh=1` so the proxy bypasses its cache; the team-schedule cache drops to 60 s during a matchday window so in-play matches reach the season schedule.

- The app fetches everything through the self-hosted **Express.js caching proxy** (`proxy/`), which fronts **ESPN's public soccer endpoints** — no API keys, no plans, real-time live scores and match clocks. See `docs/ESPN_MIGRATION.md` and `HOW_IT_WORKS.md`.
- Proxy routes: `/api/epl/today` (merged UK D-1 + D scoreboards — the WIB rollover fix), `/api/epl/team/:id` (played + upcoming season), `/api/epl/standings`, plus `/api/epl/upcoming` (7 days). Adaptive TTLs: 30 s while a match is live, 15 min idle, 30 min standings, 12 h team schedule; disk cache with stale fallback.
- Team ids are ESPN's numeric ids (Chelsea `363`, Arsenal `359`, Liverpool `364`, Man City `382`, Man United `360`, Tottenham `367`). A v1 `soccer-*` slug saved in DataStore is migrated on read.
- Standings rows are pre-flattened by the proxy (ESPN stats: `points` = league points, `pointsFor`/`pointsAgainst` = goals, `pointDifferential` = GD).

## Widget install

Long-press the home screen → Widgets → *NextLaga* → drag to a **4×2** slot. The compact layout (next match, countdown, position) is tuned for that wide-short shape. Resize it taller and the layout adapts automatically: **4×3** adds today's fixtures below the next match, and from **4×4** upward the full fixture list for the WIB day is shown (overflow shows "+N more — resize the widget taller" instead of clipping).

## Notes

- The periodic worker interval is the Android minimum (15 minutes); exact execution can be deferred by the OS (Doze/App Standby). Manual refresh is always instant.
- Free API plan: in-play scores are hidden by the provider — the app/widget show the LIVE status only and never fabricate scores; final scores appear once matches end.

## Design & club badges

- "Quiet Modern" theme (Swiss-minimal direction on an OLED dark base, blended with Chelsea identity): deep neutral navy surfaces with tonal-only hierarchy (no gradients or card borders), chalk text, one Chelsea blue accent, live red / warning amber status colors, SemiBold titles, consistent corner radii (8–24dp).
- The home-screen widget mirrors the same flat language: one surface, accent text countdown, no chip boxes.
- Every club has its crest badge, shown on the dashboard hero card, fixture rows, league table, club picker and the widget (with an abbreviation fallback for any club without a bundled crest).
- Crests are transparent PNGs from [TheSportsDB](https://www.thesportsdb.com) (free test key), bundled in `app/src/main/res/drawable-nodpi/badge_*.png` and resolved at runtime by keyword via `ClubBadges.badgeFor()` — API name variants ("Spurs", "Wolves", "Coventry City") all map correctly.
