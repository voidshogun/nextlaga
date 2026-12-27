# How EPL Match Center Works (v2 — ESPN API + Caching Proxy)

A developer-oriented walkthrough of the updated architecture: migrating from the API-Ninjas free tier to **ESPN's public soccer endpoints** via a lightweight **Express.js caching proxy** (with optional direct-device fallback), unlocking real-time live scores, match clocks, 7-day upcoming fixtures, and team crests without API keys or paywalls.

---

## 1. What Changed from v1 (API-Ninjas) to v2 (ESPN)

| Capability | v1 (API-Ninjas Free Tier) | v2 (ESPN API + Caching Proxy) |
| :--- | :--- | :--- |
| **Authentication** | Required `X-Api-Key` header | **None (`$0`, zero API keys)** |
| **Live In-Play Scores** | Hidden behind paywall (`null` during play) | **Real-time live scores + match clocks (`67'`, `HT`)** |
| **Upcoming Fixtures** | Required paging 38-match season (`offset=0..400`) | **Single range query (`?dates=YYYYMMDD-YYYYMMDD`)** |
| **Standings** | Dedicated `/v1/soccerstandings` | **ESPN v2 Standings endpoint (`/apis/v2/sports/soccer/eng.1/standings`)** |
| **Caching & Rate Protection** | Device-only (`CacheStore` in `filesDir`) | **Two-tier: Express Disk+Memory Cache + Android `CacheStore`** |

---

## 2. The Updated Architecture

Instead of having Android `WorkManager` and manual refreshes repeatedly hit ESPN directly, all network traffic routes through a tiny local/self-hosted **Express.js Caching Proxy** (or Cloudflare Worker / VPS).

```mermaid
flowchart LR
    subgraph ESPN[Upstream ESPN Public API]
        E1[scoreboard?dates=YYYYMMDD]
        E2[scoreboard?dates=7-day-range]
        E3[teams/:id/schedule]
        E4[v2/standings]
    end

    subgraph PROXY[Express.js Caching Proxy]
        P1[Adaptive TTL Engine\n30s Live / 15m Idle / 6h Upcoming]
        P2[Disk JSON Cache + Stale Fallback]
        P1 <--> P2
    end

    subgraph ANDROID[Android App & Glance Widget]
        R[MatchCenterRepository]
        CS[Local CacheStore]
        UC[Use Cases + WibClock UTC+7]
        UI[Compose UI + Glance Widget]
        R --> CS --> UC --> UI
    end

    ESPN --> PROXY
    PROXY -->|Compact Normalized JSON| R
```

---

## 3. Upstream ESPN Endpoints Mapped

| Feature | Upstream ESPN Endpoint | Proxy Route | Cache TTL |
| :--- | :--- | :--- | :--- |
| **Today's Matches & Live Scores** | `GET https://site.api.espn.com/apis/site/v2/sports/soccer/eng.1/scoreboard?dates={D-1}-{D}` | `GET /api/epl/today` | **30 sec** if any match is `in`, else **15 min** |
| **Next 7 Days Upcoming** | `GET https://site.api.espn.com/apis/site/v2/sports/soccer/eng.1/scoreboard?dates={TODAY}-{TODAY+7}` | `GET /api/epl/upcoming` | **6 hours** |
| **Favorite Club Season** | `GET https://site.api.espn.com/apis/site/v2/sports/soccer/eng.1/teams/{espnTeamId}/schedule` | `GET /api/epl/team/:teamId` | **12 hours** |
| **EPL Standings Table** | `GET https://site.api.espn.com/apis/v2/sports/soccer/eng.1/standings` | `GET /api/epl/standings` | **30 min** |

### Why `{D-1}-{D}` Solves the WIB Timezone Rollover in One Call
ESPN indexes matchdays by UK/UTC dates (`YYYYMMDD`), whereas the app operates strictly in **Asia/Jakarta (WIB, UTC+7)**. Passing a two-day range (`?dates=20261225-20261226`) fetches both UK matchdays in **one HTTP request**, ensuring late-night European kickoffs (00:30–04:00 WIB) never vanish mid-game before `WibClock` filters them.

---

## 4. Normalized JSON Contract (Proxy → Android)

The Express proxy strips ESPN's ~120 KB payload down to ~2 KB of clean, Android-friendly JSON matching your existing domain models:

### `GET /api/epl/today` & `GET /api/epl/upcoming`
```json
{
  "source": "cache",
  "cachedAt": "2026-12-26T14:55:00.000Z",
  "hasLive": true,
  "matches": [
    {
      "gameId": "espn-401878737",
      "kickoffUtc": "2026-12-26T12:30:00Z",
      "state": "post",
      "statusText": "FT",
      "clock": "",
      "home": {
        "id": "362",
        "name": "Aston Villa",
        "shortName": "AVL",
        "logo": "https://a.espncdn.com/i/teamlogos/soccer/500/362.png",
        "score": 2
      },
      "away": {
        "id": "357",
        "name": "Leeds United",
        "shortName": "LEE",
        "logo": "https://a.espncdn.com/i/teamlogos/soccer/500/357.png",
        "score": 0
      }
    }
  ]
}
```

### ESPN Team ID Mapping (Default Clubs)
Replace the old `soccer-chelsea` slug with ESPN's numeric team IDs (fetched dynamically from `/api/epl/standings`):
* **Chelsea:** `363`
* **Arsenal:** `359`
* **Liverpool:** `364`
* **Manchester City:** `382`
* **Manchester United:** `360`
* **Tottenham Hotspur:** `367`

---

## 5. Android Layer Changes (`data/` & `domain/`)

1. **`ApiClient.kt` & `SettingsRepository.kt`:**
   * Remove `X-Api-Key` interceptor and `BuildConfig` API key requirement.
   * Replace `BASE_URL` with your proxy URL (e.g., `http://10.0.2.2:3000/` for emulator or your self-hosted domain).
2. **`SafeIntegerDeserializer` Removal:**
   * ESPN returns real numeric scores (`"2"`, `"0"`) during live matches (`state == "in"`). `homeScore` and `awayScore` now populate live in both the Compose UI and the Glance home-screen widget.
3. **`MatchCenterRepository.kt`:**
   * Replace the two-UK-date loop + paged favorite-team loop with three parallel/sequential calls to `/api/epl/today`, `/api/epl/team/{teamId}`, and `/api/epl/standings`.
   * Keep `CacheStore` (`filesDir`) intact so the Glance widget renders instantaneously offline.
4. **Honest-Data Policy Update:**
   * Live matches now display **real-time scores + live match clock** (`LIVE · 67'`) instead of hiding scores. If the proxy is unreachable and cache is stale, the UI falls back to `CacheStore` and stamps the true `lastUpdated` time in WIB.