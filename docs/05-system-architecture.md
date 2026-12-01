<!-- KICKSTART_FILE: system-architecture | PROJECT: Commute Widget | VERSION: 1.0 -->
# System Architecture: Commute Widget

## 1. Overview {#overview}
A single Android app with no backend. It stores places and routes locally, calls the Google Routes API directly, and pushes the result into a Glance widget.

```
 ┌───────────── Android app (com.ori.commute) ─────────────┐
 │                                                         │
 │  Compose UI ──► RouteRepository ◄── DataStore (JSON)    │
 │      │               │                                  │
 │      ▼               ▼                                  │
 │  PlannerService ──► RoutesClient ──HTTPS──► Google      │
 │      │                                    Routes API    │
 │      ▼                                                  │
 │  SnapshotStore (DataStore) ──► CommuteWidget (Glance)   │
 │      ▲                                                  │
 │  RefreshWorker (WorkManager) ── scheduled by Scheduler  │
 │                                                         │
 │  Places Autocomplete (SDK) ──► Google Places API (New)  │
 └─────────────────────────────────────────────────────────┘
```

## 2. Modules / packages {#modules}
Single Gradle module `:app`, packages:
```
com.ori.commute
├── data/        Place, Leg, Route, Settings, RouteRepository, SettingsRepository, SnapshotStore
├── api/         RoutesClient, request/response DTOs, DurationParser, AndroidCertProvider
├── planner/     Planner (pure Kotlin, algorithm from 03-tech-specs.md#planning-algorithm), RequestBudget
├── work/        RefreshWorker, RefreshScheduler
├── widget/      CommuteWidget, CommuteWidgetReceiver, RefreshAction
├── ui/          NowScreen, PlacesScreen, RouteEditorScreen, SettingsScreen, theme/
└── AppContainer.kt, CommuteApp.kt (Application), MainActivity.kt
```
`planner/` must not import Android classes, so it can be unit tested on the JVM. It talks to an interface:
```kotlin
interface RoutesGateway {
  suspend fun drive(stops: List<Place>, departure: Instant): List<Duration>   // one per hop
  suspend fun transit(from: Place, to: Place, mode: LegType, departure: Instant): List<TransitOption>
}
```

## 3. Data flow {#data-flow}
1. `RefreshScheduler` decides the next run time: next 15-min tick inside a window, plus one-time runs 20 and 7 min before the current best leave time (FR-6.1).
2. `RefreshWorker` checks the budget → picks the active route → runs `Planner.plan(route, now)` → saves a `PlanSnapshot` → calls `CommuteWidget().updateAll(context)` → asks the scheduler to schedule the next run.
3. The widget only reads `SnapshotStore`. It recomputes the countdown text from `leave - now` each time it renders, so a 15-min-old snapshot still shows a correct countdown.
4. Because Glance widgets don't tick by themselves, schedule a cheap `UpdateWidgetWorker` (no API calls, just re-render) every 1 min when leave is under 15 min away, otherwise every 5 min while a window is active. [ASSUMED: acceptable battery cost; test on device.]
5. The refresh button in the widget runs a Glance `ActionCallback` that enqueues a one-time `RefreshWorker` (respecting the 30 s limit).

## 4. Infrastructure {#infrastructure}
- Google Cloud project with billing, APIs enabled: **Routes API**, **Places API (New)**.
- One API key, restricted to Android apps (debug + release SHA-1) and those two APIs.
- Budget alert in Cloud Billing (e.g. $5/month) as a safety net.

## 5. Deployment {#deployment}
- Personal use: `./gradlew installDebug` with the phone on USB debugging, or build a signed release APK (`./gradlew assembleRelease` with a local keystore) and sideload it.
- Add the release keystore's SHA-1 to the API key restriction before using the release build.

## 6. Future (v2) {#future}
- Israel Railways delays from the official Rail API, shown next to the train row.
- Bus real-time from the Ministry of Transport SIRI feed (needs registration).
- "Leave in 10 min" notification.
- Wear OS tile.
