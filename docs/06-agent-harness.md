<!-- KICKSTART_FILE: agent-harness | PROJECT: Commute Widget | VERSION: 1.0 -->
# Agent Harness: Commute Widget

## 1. Overview {#overview}
Read this file first, then 01 → 05. Build a native Android app (Kotlin, Compose, Glance widget) that plans Ori's car → train → bus commute with the Google Routes API.

```
01-product-brief.md        What and why
02-prd.md                  Requirements and acceptance criteria
03-tech-specs.md           Stack, data models, API calls, planning algorithm, budget
04-design-guide.md         Widget and screen layouts, colors, copy
05-system-architecture.md  Packages, data flow, refresh scheduling
06-agent-harness.md        THIS FILE: setup, build order, tests
```

## 2. Prerequisites {#prerequisites}
```bash
java -version          # 17
# Android SDK with platform 35 and build-tools; set ANDROID_HOME or sdk.dir in local.properties
adb version            # phone connected with USB debugging, or an emulator with Google Play services
```
If Android Studio is installed, its bundled JDK and SDK are fine.

## 3. Steps for Ori (one time, before the agent runs the app) {#human-setup}
1. In Google Cloud Console, create a project and turn on billing.
2. Enable **Routes API** and **Places API (New)**.
3. Create an API key. Restrict it to those two APIs.
4. After the agent scaffolds the project, run `./gradlew signingReport`, copy the debug SHA-1, and add an Android app restriction: package `com.ori.commute` + that SHA-1.
5. Put the key in `local.properties`:
   ```
   MAPS_API_KEY=your_key_here
   ```
6. Set a budget alert in Cloud Billing.

## 4. Build order {#build-order}
```
Phase 1 — Scaffold
  □ New Compose project, package com.ori.commute, minSdk 26, target 35
  □ Version catalog with Compose BOM, Glance, WorkManager, DataStore, OkHttp, kotlinx.serialization, Places SDK
  □ secrets-gradle-plugin wired to MAPS_API_KEY; .gitignore includes local.properties
  □ AppContainer + Application class

Phase 2 — Planner core (pure Kotlin, test first)
  □ Models (03-tech-specs.md#data-models) with serializers
  □ RoutesGateway interface + FakeRoutesGateway for tests
  □ Planner implementing 03-tech-specs.md#planning-algorithm
  □ Unit tests (see §6) passing

Phase 3 — Google client
  □ RoutesClient (OkHttp) implementing RoutesGateway; headers incl. X-Android-Package / X-Android-Cert
  □ DTO parsing for drive and transit responses; "1234s" duration parser
  □ RequestBudget (daily count in DataStore, cap)
  □ Debug-only "API probe" screen: runs one drive and one transit call with real places and prints the raw JSON.
    Save those JSON files under app/src/test/resources/fixtures/ (strip nothing personal into git: replace
    addresses with "Place A" etc. before committing).

Phase 4 — Storage + editing UI
  □ RouteRepository / SettingsRepository / SnapshotStore on DataStore
  □ Places screen with Autocomplete (New)
  □ Route editor with chain validation (FR-2.2) and windows
  □ Settings screen with key test and request counter

Phase 5 — Now screen
  □ Best plan card + 3 later options, direction switch, pull to refresh, "Open in Google Maps" intent

Phase 6 — Widget + background
  □ Glance CommuteWidget (4×2 and 2×2 via SizeMode.Responsive)
  □ RefreshWorker, UpdateWidgetWorker, RefreshScheduler (05-system-architecture.md#data-flow)
  □ Refresh ActionCallback with 30 s throttle
  □ Status states (NO_KEY, OFFLINE, STALE, NO_SERVICE, budget reached)

Phase 7 — On-device check
  □ ./gradlew installDebug, add widget, run through US-1 … US-5 (02-prd.md#user-stories)
```

## 5. Commands {#commands}
```bash
./gradlew assembleDebug
./gradlew installDebug
./gradlew testDebugUnitTest
./gradlew lint
adb shell cmd jobscheduler run -f com.ori.commute <job-id>   # force a WorkManager job while testing
```

## 6. Test harness {#test-harness}
JVM unit tests for `planner/` using `FakeRoutesGateway` with fixed responses and a fixed clock (`Asia/Jerusalem`):
- To work, normal morning: returns 4 plans sorted by arrival, leave times in the future.
- Heavy traffic: drive time +20 min → first train dropped, next train chosen.
- Same arrival from two trains: keeps the later leave.
- Bus wait computed correctly between train arrival + buffer and bus departure.
- Transit alternative with wrong vehicle type for the leg is rejected.
- No transit results (Saturday) → NO_SERVICE with next-day plan.
- To home route (transit first, drive last) produces correct arrival home.
- DST change day in Israel computes correct local times.

`RoutesClient` tests with MockWebServer replaying the recorded fixtures, plus 403, 429 and timeout cases.

## 7. Rules for the agent {#rules}
- Never commit `local.properties`, the API key or real home/work addresses.
- Never log request headers or the key.
- Always send `X-Goog-FieldMask`; never use `*`.
- Count every Routes API request toward the daily cap, including retries and the probe screen.
- If a field in a real response differs from 03-tech-specs.md, follow the real response and update the spec file.
- Ask Ori before adding any paid service or new Google API.
