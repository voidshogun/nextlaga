# Task: Expand NextLaga to Multi-League Support (Full Schedules, Full Standings & 5 Fan-Focused Features)

You are upgrading **NextLaga** (Node.js ES Modules Express caching proxy `server.js` + Kotlin Android Jetpack Compose & Glance Widget app, strictly operating in `Asia/Jakarta` / WIB timezone) powered by ESPN's public soccer API (`site.api.espn.com`).

Expand the architecture from single-league EPL to **All Supported Leagues** with **Full Season Schedules**, **Full League Tables**, and **5 Signature Fan-Focused Features**:

---

## 0. Multi-League Registry, Full Schedules & Full Standings (Core Expansion)

### Supported Leagues Registry (`leagues.js` / `LeagueRegistry.kt`)

Support a configurable registry of leagues with ESPN slugs, display names, short codes, country/confederation flags, and season types (`league` vs `cup`):

- **Top European Leagues:** `eng.1` (Premier League), `esp.1` (La Liga), `ita.1` (Serie A), `ger.1` (Bundesliga), `fra.1` (Ligue 1), `ned.1` (Eredivisie), `por.1` (Primeira Liga)
- **Continental & International:** `uefa.champions` (UEFA Champions League), `uefa.europa` (UEFA Europa League), `uefa.europa.conf` (Conference League), `fifa.world` (FIFA World Cup)
- **Domestic & Asian:** `idn.1` (BRI Liga 1 Indonesia), `afc.champions` (AFC Champions League Elite)
- **Domestic Cups:** `eng.fa` (FA Cup), `eng.league_cup` (Carabao Cup), `esp.copa_del_rey` (Copa del Rey)

### Backend Endpoints (`server.js`)

1. **`GET /api/leagues`**
   - Returns the supported leagues catalog, grouped by category (`Top Europe`, `Continental`, `Indonesia & Asia`, `Domestic Cups`), including default season year and crest URLs.
2. **`GET /api/:league/schedule/full?season=2026`**
   - Fetches the **entire season fixture list** for `:league` using ESPN's date-range query (`?dates=YYYY0701-YYYY0630` or season calendar chunks, merged and deduplicated by `event.id`).
   - Group matches by **Matchweek / Round** (`week` / `season.type.name`, e.g., `"Matchweek 18"`, `"Quarterfinals"`).
   - Cache TTL: **12 hours** on disk (`./cache/full_schedule_${league}_${season}.json`), with background refresh only for the active matchweek window.
3. **`GET /api/:league/standings`**
   - Fetches ESPN's standings endpoint (`https://site.api.espn.com/apis/v2/sports/soccer/:league/standings`).
   - Handle both **single-table leagues** (EPL, La Liga, Liga 1) and **multi-group/phase competitions** (UCL league phase / World Cup groups).
   - Normalize every row with: `rank`, `teamId`, `teamName`, `shortName`, `logo`, `played`, `wins`, `draws`, `losses`, `goalsFor`, `goalsAgainst`, `goalDifference`, `points`, `form` (last 5), and `qualificationZone` (extracted from ESPN `note.description` / `note.color` — e.g., `"Champions League"`, `"Europa League"`, `"Relegation"`).
   - Cache TTL: **30 minutes**.
4. **`GET /api/multi/today?leagues=eng.1,esp.1,ita.1,uefa.champions,idn.1`**
   - Aggregates today's matches across multiple selected leagues in parallel (using Promise.allSettled + per-league cache), handling the `UTC -> WIB (UTC+7)` two-date boundary so early-morning kickoffs (`00:00–06:30 WIB`) never disappear mid-game.
   - Adaptive TTL: **30 seconds** if ANY match across selected leagues is `state === "in"`, otherwise **15 minutes**.
5. **`GET /api/:league/team/:teamId/full`**
   - Fetches a club's complete season schedule across its primary league AND continental/cup competitions (merging `/teams/:teamId/schedule` across active league slugs) so fans see every competition their favorite club plays in.

### Android App Navigation & Screens

- **League Switcher Bar:** Add a horizontal scrollable league filter pill bar (`All My Leagues`, `EPL`, `UCL`, `La Liga`, `Serie A`, `Liga 1`, etc.) at the top of **Fixtures** and **Standings** screens.
- **Full Schedule Screen (`FixturesScreen`):**
  - Tabs for **"Today (WIB)"**, **"Upcoming (7 Days)"**, and **"Full Season (By Matchweek)"** with a matchweek dropdown/stepper (`MW 1` ... `MW 38`) that auto-scrolls to the current active matchweek.
- **Full Standings Screen (`StandingsScreen`):**
  - Supports league selector + group tabs (for cup/group competitions), qualification color indicators (UCL blue, UEL orange, Relegation red), full stats columns (`MP, W, D, L, GD, PTS`), last-5 form dots, and tap-to-inspect club schedule.
- **Multi-Club Favorites (`SettingsRepository`):**
  - Allow selecting **1 Primary Favorite Club** (featured on the Glance Widget hero card) + **Followed Leagues/Clubs** for the combined Today & Upcoming feeds.

---

## 1. "Rival Radar" (Standings Impact & Live Table Shift)

- **Backend (`server.js`):**
  - Using cached standings for `:league`, identify **Table Rivals**: clubs within **±3 points** or **±2 positions** of the user's `favoriteTeamId`.
  - Tag fixtures involving any Table Rival with `"isRivalMatch": true` and `"rivalImpactNote"` (e.g., `"2 pts behind Chelsea"`).
  - When a rival or favorite match is live (`state === "in"`), compute live provisional standings (`+3` winner / `+1` draw) and return `"projectedRank"` and `"rankDelta"` (e.g., `#4 -> #5`).
- **Android UI & Widget:**
  - Show a **"RIVAL"** badge on qualifying matches across all leagues and display a live rank-shift banner (`"Live Table: #4 -> #5"`) when scores affect the favorite club's position.

---

## 2. Anti-Spoiler Mode (Spoiler-Free Early-Morning Matches)

- **Android Preferences & UI:**
  - Add a persistent `spoilerFreeMode` toggle in Settings + quick eye-icon toggle on Dashboard & Widget.
  - Mask scores (`"? - ?"`) and hide scorer timelines for any live (`in`) or recently finished (`post`, `<12h` ago) match whose kickoff falls between **00:00 WIB and 06:30 WIB** until the user taps **"Reveal Score"** (`revealedEventIds`).
  - On Glance Widgets, display `"FT · TAP TO REVEAL"` when masked.

---

## 3. 1-Tap Matchday Poster Generator (Shareable Nobar / Story Card)

- **Android UI (`MatchdayPosterSheet.kt`):**
  - Add a **"Share Matchday Card"** action on any fixture across any league.
  - Render a clean, high-contrast "Quiet Modern" **9:16 (1080×1920)** or **4:5 (1080×1350)** poster composable showing: League crest & Matchweek, Home & Away crests + names, exact **WIB** kickoff date/time (`"MINGGU, 27 DES · 03:00 WIB"`), Stadium name, and `"NextLaga"` branding.
  - Export to PNG in `cacheDir/shared_posters/` and launch `Intent.ACTION_SEND` via `FileProvider` for instant WhatsApp / IG Story sharing.

---

## 4. "Form & Momentum" Badges (Zero-Clutter Streak Indicators)

- **Backend (`server.js`):**
  - Compute momentum badges per team from standings form & recent results:
    - `4+ consecutive wins` -> `{ "code": "ON_FIRE", "label": "On Fire (4W)" }`
    - `3+ consecutive clean sheets` -> `{ "code": "SOLID_WALL", "label": "Clean Sheet Streak (3)" }`
    - `3+ consecutive losses` -> `{ "code": "SLUMP", "label": "Winless Run (3L)" }`
    - `5+ unbeaten` -> `{ "code": "UNBEATEN", "label": "Unbeaten (5)" }`
    - Default -> last-5 string (`"W-W-D-L-W"`).
- **Android UI:**
  - Show compact `W/D/L` form dots and momentum pill under team names on the Hero Next-Match card and Standings rows.

---

## 5. Head-to-Head & Micro Match Drama (ESPN Summary Endpoint)

- **Backend (`server.js`):**
  - Add `GET /api/:league/match/:eventId/summary` proxying:
    `https://site.api.espn.com/apis/v2/sports/soccer/:league/summary?event=:eventId`
  - Cache TTL: **45 seconds** (live `in`), **24 hours** (finished `post`), **6 hours** (upcoming `pre`).
  - Extract compact payload (`<5 KB`):
    1. `keyEvents`: goals, penalties, own goals, red cards (`minute`, `teamId`, `playerShortName`, `type`).
    2. `h2hSummary`: last 5 meetings (`date`, `homeShortName`, `awayShortName`, `homeScore`, `awayScore`, `winnerTeamId`) + aggregate W-D-L record.
- **Android UI & Glance Widget:**
  - **Widget (Medium/Tall):** Show single-line goal & red-card micro timeline under active/finished match scores (e.g., `⚽ Palmer 23', 67' (P) · 🟥 81'`), respecting `spoilerFreeMode`.
  - **Match Detail Bottom Sheet:** Display full key events timeline and last-5 H2H history when tapping any match row.

---

## Engineering Guardrails

1. **Strict Proxy Architecture:** All upstream ESPN requests stay inside Express `server.js` with two-tier caching (in-memory + `./cache/*.json`), `User-Agent` headers, and stale-while-revalidate fallback on network errors.
2. **Strict WIB Time Contract:** Every date grouping, matchweek filter, anti-spoiler window (`00:00–06:30 WIB`), and poster timestamp must use `Asia/Jakarta` (`UTC+7`).
3. **Null-Safe Multi-League Parsing:** Smaller leagues or cup rounds on ESPN may omit standings notes, H2H history, or player names—handle missing fields gracefully without crashes.
