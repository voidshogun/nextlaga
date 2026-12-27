# Build a Complete Android App: EPL Match Center

Act as a senior Android engineer. Build a complete, production-quality Android application named **EPL Match Center**.

## 1. Technology Stack

- Kotlin

- Android Studio

- Jetpack Glance for Home Screen widgets

- Material 3 for application UI

- Retrofit + OkHttp for API requests

- API Ninjas Football API

- Preferences DataStore for settings

- WorkManager for background updates

- Kotlin Coroutines

- Gson or Kotlin Serialization for JSON parsing

## 2. Application Configuration

- App name: EPL Match Center

- Package: com.example.eplmatchcenter

- Minimum SDK: 26

- Target the latest stable Android SDK available.

- Default favorite club: Chelsea FC.

- Widget target size: Medium (4x3).

- Default timezone: Asia/Jakarta (WIB, UTC+7).

## 3. Mandatory Features

### A. Today's EPL Fixtures

Display all English Premier League fixtures for the current date in WIB.

### B. Favorite Club Fixtures

- Default favorite club: Chelsea.

- Allow users to change their favorite club.

- Display upcoming fixtures and recent results.

- Highlight favorite club matches.

### C. Live Scores

- Display live match status and scores when provided by the API subscription.

- Clearly distinguish live, scheduled, halftime, postponed, and finished matches.

- Never fabricate live scores.

- Clearly indicate when live data is unavailable.

### D. Match Status

Support:

- Scheduled

- Live / In Progress

- Half Time

- Full Time

- Postponed

- Cancelled

Map these statuses according to actual API responses.

### E. Next Match Countdown

- Calculate countdown based on actual kickoff timestamp.

- Display days, hours, and minutes.

- Use Asia/Jakarta timezone.

- Handle postponed and rescheduled matches.

### F. EPL Standings

- Display Chelsea's current league position.

- Show four clubs around Chelsea in the table.

- Display points, matches played, wins, draws, losses, and goal difference.

## 4. API Integration

Use API Ninjas:

- GET /v1/soccermatches

- GET /v1/soccerstandings

Base URL:  
https://api.api-ninjas.com/

Authentication:  
X-Api-Key: YOUR_API_KEY

Requirements:

- Use a configurable API key.

- Never hardcode production secrets.

- Handle HTTP errors, rate limits, empty responses, and network failures.

- Avoid unnecessary duplicate API requests.

- Cache the latest successful responses.

- Do not assume undocumented response fields.

- Validate actual API response schemas before implementing models.

- Never fabricate unavailable data.

## 5. Timezone Requirements

This is mandatory.

All displayed dates and times must use:

Asia/Jakarta

UTC+7 / WIB

Requirements:

- Convert API kickoff timestamps correctly.

- Correctly handle UTC offsets and daylight saving time.

- Today's fixtures must be selected based on WIB calendar dates.

- Countdown must calculate from actual kickoff instants.

- Never display UTC or UK local time to the user.

- Clearly display WIB in the interface.

## 6. Android Widget

Implement a Jetpack Glance widget.

Target size:  
4 columns × 3 rows.

Design:

- Samsung One UI inspired.

- Dark navy background.

- Chelsea blue accents.

- Rounded corners.

- Clean typography.

- Responsive layout.

- Readable on Samsung Home Screen.

Widget content:

1. EPL Match Center header.

2. Today's fixtures.

3. Live match indicator.

4. Chelsea next match.

5. Next match countdown.

6. Chelsea league position.

7. Last updated timestamp in WIB.

The widget must support resizing and graceful fallback for smaller dimensions.

## 7. Background Processing

Implement WorkManager:

- Periodic background refresh, minimum interval 15 minutes.

- Manual refresh from the app.

- Refresh on initial app launch.

- Network connectivity handling.

- Exponential backoff on failures.

- Persistent cached data.

- Update all active widgets after successful refresh.

Do not promise exact 15-minute execution because Android may defer background jobs.

## 8. Application Screens

Create:

- Home Dashboard

- Favorite Club Selection

- EPL Fixtures

- League Standings

- Settings

- API Connection Status

Allow users to manually refresh the data.

## 9. Project Structure

Use clean architecture:

data/  
api/  
repository/  
preferences/  
local/

domain/  
model/  
usecase/

ui/  
dashboard/  
fixtures/  
standings/  
settings/

widget/  
worker/  
components/

## 10. Quality Requirements

- All source files must be complete.

- No pseudocode.

- No TODO placeholders for mandatory functionality.

- No undefined classes or missing dependencies.

- No broken imports.

- No invented API response schemas.

- Proper error handling.

- Proper coroutine lifecycle management.

- Handle widget configuration and updates correctly.

- Include AndroidManifest.xml.

- Include Gradle configuration.

- Include required XML resources.

- Include a README with setup instructions.

## 11. Build and Delivery

The final deliverable must include:

1. Complete Android Studio project.

2. All Kotlin source files.

3. Working API integration.

4. Working Jetpack Glance widget.

5. DataStore and WorkManager integration.

6. README setup instructions.

7. Debug APK.

8. Release APK build instructions.

Before delivery:

- Compile the complete project.

- Fix all compilation errors.

- Verify API parsing against actual responses.

- Verify timezone conversion to WIB.

- Verify widget installation and rendering.

- Verify offline fallback.

- Provide the APK and complete project source.

Do not stop after explaining the architecture. Implement the actual project and deliver buildable source code and APK.
