# How NextLaga Works

A developer-oriented walkthrough of the app's internals: how data moves from ESPN's public soccer API (through the self-hosted caching proxy, across **14 competitions**) into the screens and the home-screen widget, how refreshes are triggered, and the rules the app follows around time, caching and honest fallbacks.

For features, setup and building see [README.md](README.md). The history of the v1 → v2 migration (API-Ninjas → ESPN proxy) lives in [`docs/ESPN_MIGRATION.md`](docs/ESPN_MIGRATION.md).

---

## 1. The big picture

The app is a single-module Kotlin project with a clean, manual (framework-free) layering. All football data comes from **ESPN's public soccer API, read through a self-hosted Express.js caching proxy** — the app itself never talks to ESPN, and there is **no API key anywhere**.

```
            ┌────────────────────── VPS (belanga.dev) ──────────────────────┐
            │  nginx + TLS (nextlaga.belanga.dev) ──► pm2 "epl-proxy" :3140  │
            │                                          │                     │
            │            Express caching proxy ────────┘  (proxy/server.js)  │
            │              │  memory cache + disk JSON (.cache/)             │
            └──────────────┼────────────────────────────────────────────────┘
                           │  failover: site.api.espn.com ⇄ site.web.api.espn.com
                           ▼
                    ESPN public soccer API + crest CDN

 ┌───────────────────────────── Android ─────────────────────────────┐
 │                                                                    │
 │  MainActivity            Glance widget receiver    WorkManager     │
 │  (Compose UI)            (NextLagaWidget)    (worker)        │
 │        │                        │                       │           │
 │        ▼                        ▼                       ▼           │
 │  ViewModels ──► USE CASES (domain/usecase) ◄──────── app launch    │
 │                        │                                           │
 │                        ▼                                           │
 │  MatchCenterRepository (data/repository) — single source of truth  │
 │    │                 │                    │                        │
 │    ▼                 ▼                    ▼                        │
 │  NextLagaApiService  CacheStore          SettingsRepository        │
 │  (Retrofit+OkHttp    (JSON files in      (Preferences DataStore)   │
 │   → proxy)           filesDir)                                     │
 └────────────────────────────────────────────────────────────────────┘
```

```mermaid
flowchart LR
    subgraph triggers[Refresh triggers]
        A[App launch] --> W
        B[Manual refresh / pull] --> W
        C[Widget refresh button] --> W
        D[Periodic worker every 15 min] --> W
    end
    W[MatchRefreshWorker / RefreshDataUseCase] --> R
    subgraph repo[MatchCenterRepository - mutex + TTLs]
        R[refresh force?]
    end
    R -->|1| P1[proxy /api/epl/today]
    R -->|2| P2[proxy /api/epl/team/favoriteId]
    R -->|3| P3[proxy /api/epl/standings]
    subgraph vps[Express proxy on VPS - memory + disk cache, adaptive TTLs]
        P1 --> E[ESPN soccer API<br/>host failover]
        P2 --> E
        P3 --> E
    end
    P1 --> CACHE
    P2 --> CACHE
    P3 --> CACHE
    subgraph store[On-disk state]
        CACHE[CacheStore - 3 JSON files]
        DS[DataStore - favorite / outcome]
    end
    CACHE --> UC[Use cases filter / sort / snapshot]
    DS --> UC
    UC --> APP[Compose screens]
    UC --> WG[Glance widget]
```

Everything is wired through `di/ServiceLocator.kt`, initialized once in `NextLagaApp.onCreate()` — there is no Hilt/Dagger.

---

## 2. The caching proxy (`proxy/server.js`)

A small Node 22 + Express service deployed on the Belanga VPS (`pm2` app `epl-proxy` on `127.0.0.1:3140`, published via nginx as **https://nextlaga.belanga.dev** with a Let's Encrypt certificate). It exists to: hide ESPN's raw responses behind a stable contract, cache aggressively, and survive ESPN's quirks.

### Routes

Every route takes `?league=<slug>` — one of `eng.1` (Premier League), `esp.1` (LaLiga), `ita.1` (Serie A), `ger.1` (Bundesliga), `fra.1` (Ligue 1), `ned.1` (Eredivisie), `idn.1` (Indonesian Super League); default `eng.1`. `?fresh=1` bypasses the cache read (the app sends it on manual refreshes for truly live data).

| Route | What it does |
|---|---|
| `GET /api/epl/today` | ESPN scoreboards for UK dates **D-1 and D**, merged + deduped — exactly the WIB "today" window |
| `GET /api/epl/upcoming` | scoreboards for the next ~9 UK dates merged — the fixtures horizon |
| `GET /api/epl/team/:teamId` | one club's **full 38-match season**: ESPN schedule `?seasontype=1` (played) + `?fixture=true` (upcoming), merged |
| `GET /api/epl/standings` | full table; ESPN's quirky stat list flattened (see below) |
| `GET /api/epl/logo/:teamId` | club crest PNG from ESPN's CDN — validated (PNG magic + size) and disk-cached with `Cache-Control: immutable` (7 days) |
| `GET /health` | liveness probe |

### Normalized contract

**Matches** — `{ cachedAt, hasLive, matches: [...] }` where each match is:

```
{ gameId: "espn-<id>", kickoffUtc: "<ISO-8601 Z>", state: "pre|in|post",
  statusText: "FT" | "HT" | "67'" | ..., clock / displayClock (live only),
  venue: "Villa Park, Birmingham",
  home / away: { id, name, shortName, logo, score } }
```

**Standings** — `{ cachedAt, rows: [...] }` where each row is:

```
{ rank, team: { id, name, shortName, logo }, played, won, drawn, lost,
  goalsFor, goalsAgainst, goalDifference, points, pointsDeducted, qualification }
```

### ESPN quirks the proxy absorbs

- **Datacenter IP blocking.** `site.api.espn.com` answers Akamai 403 to some cloud IPs (including the VPS). The proxy tries it first and **fails over to `site.web.api.espn.com`** — the same API, different edge — so dev machines and the VPS both work with one code path.
- **Date ranges are rejected.** Scoreboard `?dates=A-B` returns HTTP 400, so the proxy fetches **single dates and merges** (two dates for "today", nine for "upcoming").
- **Season schedule is split.** The default team schedule returns played matches only; `?fixture=true` returns upcoming ones. The proxy merges both into the full 38-match season.
- **Standings stat names don't match reality.** ESPN's `stats[].name` mapping is translated: `points` → points, `pointsFor` → goals for, `pointsAgainst` → goals against, `pointDifferential` → goal difference, plus deductions and the qualification note.

### Caching

- **Two tiers:** an in-memory `Map` in front of per-endpoint JSON files in `.cache/`, written atomically (tmp + rename) — restarts keep a warm cache, and cold starts don't stampede ESPN.
- **Adaptive TTLs:** today **30 s** while any match is live (`hasLive`), else **15 min**; upcoming **6 h**; team schedule **12 h**, dropping to **60 s** whenever a matchday is underway (a kickoff within −3.5 h … +3 h) so LIVE states flow into season schedules; standings **30 min** (manual `?fresh=1` refreshes give a live table).
- **Stale fallback:** if ESPN is unreachable, the proxy serves the stale payload flagged with the original `cachedAt` rather than erroring — the app renders it honestly with its real timestamp.

There is **no database on the VPS — by design.** Per-endpoint JSON files are the right tool at this traffic level; the MySQL instance on the VPS is intentionally unused (it would only earn its keep for score history / analytics).

## 3. The app's API layer (`data/api/`)

- **One base URL, no auth.** `ApiClient.BASE_URL = BuildConfig.PROXY_BASE_URL`, injected at build time from the project-root `.env` (`PROXY_BASE_URL=https://nextlaga.belanga.dev/` in production; the emulator default is `http://10.0.2.2:3000/`). Plain Retrofit + Gson — no key interceptor.
- **Four endpoints** map 1:1 onto the proxy routes (`getToday`, `getUpcoming`, `getTeamSchedule(@Path teamId)`, `getStandings`); DTOs mirror the normalized contract exactly.
- **Status mapping** (`domain/model/Mappers.kt`): proxy `state` `in` → **LIVE** (or **HT** when the status text says half-time), `post` → **FINISHED**, `pre` → **SCHEDULED** unless the text says postponed / cancelled / suspended / delayed. Scores are captured before team mapping; kickoff instants are parsed as ISO-8601.
- **Timeouts** are short and explicit (15 s connect / 20 s read+write) so the widget's refresh action can't hang.

## 4. The time contract (`domain/time/WibClock.kt`)

Every date and time shown to the user is **Asia/Jakarta (WIB, UTC+7)**. The rule is enforced in one object:

- Kickoffs arrive as UTC instants (`2026-10-24T14:00:00Z`); they are only ever converted *through* `WibClock.ZONE`.
- **"Today" is a WIB calendar day**, never UTC or UK time (`wibToday()` / `wibDate(instant)`).
- Countdowns (`countdownTo`) are computed from the actual kickoff instant — never from a display string — and return `null` once kickoff has passed (postponed matches show "kick-off TBC" rather than a wrong countdown).
- Display helpers: `formatKickoff` ("EEE d MMM · HH:mm WIB"), `formatWibDate` ("EEE d MMM" — used on upcoming-fixture rows), `formatDayHeading`, `formatLastUpdated`.

## 5. The repository (`data/repository/MatchCenterRepository.kt`)

The single source of truth. Its `refresh(force)` does three proxy calls in order:

1. **`/api/football/today?league=<L>`** → today's WIB fixture window (the proxy has already done the two-UK-date merge).
2. **`/api/football/team/<favoriteId>?league=<L>`** → the favorite club's full season, powering the *next / upcoming / recent* sections.
3. **`/api/football/standings?league=<L>`** → the favorite club's league table.

`<L>` is the favorite club's league (an ESPN slug like `eng.1` or `idn.1`) — it follows the club picked in My Club. Force refreshes append `fresh=1`, so the proxy bypasses its own cache and the table is live on matchdays.

Guards around those fetches:

- **Mutex coalescing** — the widget button, a manual refresh and the periodic worker can all fire at once; `refreshMutex` guarantees only one actual refresh runs, everyone else waits and reuses it.
- **TTLs** — with `force = false`, an endpoint whose cache is younger than its TTL is skipped: today **5 min**, season **30 min**, standings **30 min** (dropping to **5 min** while a match is in play, so periodic refreshes keep the table live). Manual refreshes use `force = true` and always hit the network with `fresh=1`.
- **Every outcome is recorded** (`RefreshOutcome` with per-endpoint `EndpointStatus`, HTTP codes, normalized error messages for 5xx / offline) into DataStore — that's what the *Status* screen renders.
- **Every successful response is persisted** via `CacheStore` for offline fallback.

## 6. Caching and settings (`data/local`, `data/preferences`)

- **`CacheStore`** keeps three JSON files in `filesDir` (`cache_today_matches.json`, `cache_favorite_matches.json`, `cache_standings.json`), written atomically (tmp file + rename). These files are the widget's data source and the app's offline fallback — screens always render *from cache* and never block on the network.
- **`SettingsRepository`** (Preferences DataStore) holds: favorite club id+name+league (default `"363"` / "Chelsea" in `eng.1` — ESPN numeric ids and league slugs), the last-updated timestamp and the last refresh outcome (JSON). There is no API-key setting anymore. Old preferences are migrated on read: legacy v1 ids like `soccer-chelsea` or `arsenal` map to their ESPN numeric ids (`363`, `359`, …); unknown legacy ids fall back to the default.

## 7. Use cases (`domain/usecase/`)

Pure transform layer: read cache + settings → produce a UI-ready snapshot. No network, no Android UI.

| Use case | Output |
|---|---|
| `GetTodayFixturesUseCase` | `FixturesSnapshot` — all matches whose **WIB kickoff date == today**, sorted by kickoff |
| `GetFavoriteClubFixturesUseCase` | `FavoriteClubSnapshot` — `nextMatch` (first unfinished, incl. live and rescheduled), `upcoming` (next 5), `recent` (last 5 finished); ignores cache that belongs to a previously selected club |
| `GetStandingsUseCase` | `StandingsSnapshot` — full table sorted by rank + favorite entry + the two clubs above/below |
| `GetEplClubsUseCase` | club list for the favorite picker for the chosen league, derived from cached standings rows with verified ESPN ids — ids are never invented; the picker fetches a league's table live the first time (`repository.clubsForLeague`) |
| `RefreshDataUseCase` | delegates to `repository.refresh(force)` |

**Matchday labels** — ESPN exposes no round numbers, so "Matchday X of N" is computed from the favorite club's `gamesPlayed` (+1, clamped to the season length): 38 rounds for the Premier League / LaLiga / Serie A, 34 for Bundesliga / Ligue 1 / Eredivisie / Liga 1. It shows on the Dashboard hero, the Fixtures heading, My Club and the widget. The favorite-club snapshot also **unions the season schedule with today's window**, so a match in play right now always surfaces as "Next" even when the season cache predates kick-off.

## 8. Club crests (`domain/model/ClubBadges.kt`, `ui/components/ClubBadge.kt`)

Three-step fallback so a club badge **always** renders, even for promoted clubs with no bundled asset (e.g. Ipswich Town):

1. **Bundled badge** — `ClubBadges.badgeFor(id, name)` matches the 20 classic clubs against PNGs in `res/drawable-nodpi`.
2. **Proxy-cached ESPN crest** — for numeric ids without a bundled asset, `espnCrestUrl(id)` points at `PROXY_BASE_URL/api/football/logo/<id>` and renders via Coil `AsyncImage`. The device never touches ESPN's CDN directly.
3. **Abbreviation circle** — themed initials as the last resort.

The widget uses the same pipeline but **prefetches** crests to `filesDir/espn_badges/<id>.png` (parallel downloads on `Dispatchers.IO`, 5 s timeouts, files under 1 KB treated as corrupt) and decodes them with `BitmapFactory` — Glance widgets can't use Coil directly.

## 9. The app UI (`ui/`)

- `MainActivity` → `NextLagaApp` sets up a `NavController` with five bottom destinations (`dashboard`, `fixtures`, `standings`, `favorite`, `settings`) plus `status` (pushed from Settings, with a back arrow instead of bottom nav). Bottom-bar navigation resets to the top of each tab and **Home always lands fresh on the Dashboard** (tab state-restore quirk fixed deliberately).
- Every screen's ViewModel extends **`RefreshableViewModel`**: on init it loads its snapshot from the caches (`loadData()`), and exposes `refresh(force = true)` which runs the network refresh, re-renders all widgets, then reloads from cache. Data loading is deliberately launched on `Dispatchers.Default` and error-contained so a data failure can never crash the app — screens show empty states instead.
- Screens: **Dashboard** ("NextLaga" headline — next-match hero with matchday + countdown, live now, today's fixtures), **Fixtures** (in play + all fixtures today, matchday in the heading), **Standings** (league-titled table with favorite strip and qualification color bars), **My Club** (live-aware next-match header, upcoming fixtures with date labels, recent results, plus the **league switcher + club picker** covering all 14 competitions), **Settings** (data source card showing the proxy URL, data & sync, about), **Status** (per-endpoint refresh results).
- All of them share the components in `ui/components/` (`MatchRow`, `CountdownChips`, `SectionHeader`, `EmptyState`) and the **"NextLaga"** theme in `ui/theme/` — OLED-dark neutral charcoal surfaces, single vivid-green brand accent (`#00CD5F`), SemiBold titles, no gradients or borders.

## 10. The home-screen widget (`widget/`)

A Jetpack **Glance** app widget (`NextLagaWidget` + receiver declared in the manifest, metadata in `res/xml/nextlaga_widget_info.xml`). A dedicated deep-dive lives in [HOW_THE_WIDGET_WORKS.md](HOW_THE_WIDGET_WORKS.md).

- **Data:** `WidgetDataProvider.load()` re-runs the same use cases against the cache and **prefetches missing crests** (§8) — the widget never does its own networking. It composes one `WidgetData` (favorite next match, today's matches, live subset, last-updated stamp).
- **Header:** `NEXTLAGA` wordmark plus a ↻ refresh button.
- **Responsive tiers** via `SizeMode.Responsive`, keyed on placed height:
  - **SHORT (4×2, <180dp)** — the favorite club's next fixture as one compact row (badges, pairing, countdown), then as many of today's fixtures as the height budget fits (`showLabel = false`).
  - **MEDIUM (4×3, <260dp)** — two-line next-match block (incl. countdown + league position) + fixture rows with day labels (`showLabel = true`).
  - **TALL (4×4+)** — all of today's fixtures; when they genuinely don't fit it shows **"+N more — resize the widget taller"** instead of clipping.
  - Rows overflow math: `rows = (height − reserved) / 17` clamped to 1…15, with `reserved` = 80 (short) or 138 (medium/tall).
  - The MEDIUM/TALL next-match block's second row shows the favorite's league position when available, otherwise the short matchday label (`MD 17/38`).
- **Interactions:** tapping anywhere on the widget opens the app; the header ↻ button enqueues a one-time refresh work request.
- After *any* refresh attempt — success or failure — `EplWidgetUpdater.updateAll()` re-renders every placed widget from the latest cache, so the home screen never shows stale data silently.

## 11. Background refresh (`worker/MatchRefreshWorker.kt`)

`NextLagaApp.onCreate()` schedules:

- **Periodic work** every **15 minutes** (Android's minimum) with a `NetworkType.CONNECTED` constraint and exponential backoff (30 s base), enqueued with `KEEP` so re-launches don't reset the schedule.
- **One-time work** on app launch (`REPLACE` policy — a manual refresh replaces any queued duplicate).

The worker runs `refresh(force = false)` (TTLs apply — it won't waste requests), then updates the widget and returns `retry()` on failure. Android may defer background work (Doze/App Standby); the app never promises a schedule — it always shows the true "last updated" time in WIB.

## 12. Refresh triggers, end to end

| Trigger | Path | Force? |
|---|---|---|
| App cold start | `Application.onCreate` → one-time worker | no |
| Pull-to-refresh / refresh button in app | `ViewModel.refresh(force = true)` | **yes** |
| Widget ↻ button | one-time work request | no |
| Widget tap | opens `MainActivity` (no refresh by itself) | — |
| Periodic | WorkManager every ≥15 min | no |
| App launch `onCreate` (UI side) | ViewModels load from cache instantly | — |

## 13. Honest-data policy

The app never fabricates football data:

- Live matches show a **LIVE** status with the real clock and real scores straight from ESPN; half-time is detected from the status text.
- If the proxy is unreachable, screens and the widget render the **stale cached snapshot with its true WIB timestamp** rather than pretending it's fresh.
- The only place data health is explained in technical terms is the **Status** screen (per-endpoint results + the proxy URL); the app and widget surfaces just show status without nagging.

## 14. Key files cheat-sheet

| File | Responsibility |
|---|---|
| `di/ServiceLocator.kt` | manual DI graph, built once |
| `data/api/ApiClient.kt` | Retrofit/OkHttp setup → `BuildConfig.PROXY_BASE_URL` |
| `data/api/ApiDtos.kt` | DTOs mirroring the proxy's normalized contract |
| `domain/model/Mappers.kt` | DTO → domain, ESPN state → `MatchStatus` mapping |
| `data/repository/MatchCenterRepository.kt` | refresh orchestration, mutex, TTLs, outcome recording |
| `data/local/CacheStore.kt` | 3 JSON caches, atomic writes, offline fallback |
| `data/preferences/SettingsRepository.kt` | favorite club persistence + legacy-id migration, outcome storage |
| `domain/time/WibClock.kt` | WIB zone contract, formats, countdown math |
| `domain/usecase/UseCases.kt` | cache → snapshot transforms |
| `domain/model/League.kt` | the seven supported leagues (ESPN slugs + season lengths) |
| `domain/model/ClubBadges.kt` | bundled-badge rules + proxy crest URLs |
| `ui/common/RefreshableViewModel.kt` | base ViewModel: load-from-cache + force refresh |
| `widget/NextLagaWidget.kt` | Glance widget, 3 responsive tiers, crest prefetch, tap/refresh actions |
| `widget/EplWidgetUpdater.kt` | re-render all placed widgets |
| `worker/MatchRefreshWorker.kt` | periodic + one-time background refresh |
| `NextLagaApp.kt` | init DI, schedule workers |
| `proxy/server.js` | Express caching proxy (routes, TTLs, ESPN quirks, crest cache) |

---

## 15. What v2.0.0 added (the multi-league era)

The v2.0.0 build turns the single-league viewer into a multi-league fan hub:

- **14-competition registry** - LeagueRegistry.kt app-side, proxy/src/leagues.js proxy-side: top-European leagues (eng.1, esp.1, ita.1, ger.1, ra.1, 
ed.1, por.1), continental competitions (uefa.champions, uefa.europa, uefa.europa.conf, ifa.world) and domestic cups (eng.fa, eng.league_cup, esp.copa_del_rey). The proxy is now a modular ESM package 
extlaga-proxy: server.js + src/leagues.js + src/espnClient.js + src/cacheManager.js + src/analytics.js.
- **v2 endpoints** (league carried in the path, not the query): /api/{league}/schedule/full (season built from scoreboard month chunks, matchweeks reconstructed chronologically), /api/{league}/standings (groups + form + momentum + qualification colors), /api/multi/today?leagues=... (one call for every followed league), /api/{league}/team/{teamId}/full (a club across league + cups), /api/{league}/match/{eventId}/summary (key events + last-5 H2H read from seasonseries), /api/leagues (catalog with season years and crests) and /api/{league}/analytics/rivals (server-side parity for the app's local rival math). Legacy /api/epl/* + /api/football/* routes stay untouched for shipped v1.2.1 installs.
- **Rival Radar** - computed locally in the app (GetRivalRadarUseCase) from cached standings so it works offline: rivals are teams within +/-3 points or +/-2 table positions; live matches are re-ranked (+3 win, +1 draw, sorted by points/GD/GF) and the favorite's own live match gets a "Live Table: #N" pill.
- **Anti-spoiler mode** (SpoilerPolicy) - matches kicking off 00:00-06:30 WIB that are live or finished within 12 h are masked: scores render as "? - ?" with "FT - TAP TO REVEAL" until the row is tapped. Reveals are stored per event id in DataStore and cleared when the toggle is switched off. The widget applies the same policy in WidgetDataProvider.
- **1-tap matchday poster** (MatchdayPosterSheet.kt) - renders the favorite's next match as a 1080x1350 PNG with ndroid.graphics (bundled crest badges with an espn_badges disk-cache fallback, Indonesian WIB date line, NextLaga logotype watermark) and shares through FileProvider (\.fileprovider, paths in es/xml/file_paths.xml).
- **Match detail sheet + micro timeline** - tapping a fixture opens a ModalBottomSheet that loads the summary endpoint (45 s TTL while live, 6 h pre-match, 24 h post-match) and lists key events and the last-5 head-to-head; MatchRefreshWorker prefetches the favorite club's live summary so the widget can show a one-line micro timeline under the next match.
- **BREAKING: package rename** - com.example.eplmatchcenter -> id.nextlaga.app, so v2.0.0 installs side-by-side with v1.2.1 rather than upgrading it. The DataStore file name (epl_match_center_settings) was deliberately kept.