<!-- KICKSTART_FILE: tech-specs | PROJECT: Commute Widget | VERSION: 1.0 -->
# Tech Specs: Commute Widget

## 1. Stack {#stack}
| Area | Choice |
|---|---|
| Language | Kotlin 2.x, JDK 17 |
| Build | Gradle (Kotlin DSL), Android Gradle Plugin 8.x, version catalog `libs.versions.toml` |
| SDK | minSdk 26, target/compile SDK 35 |
| UI | Jetpack Compose (Material 3) |
| Widget | Jetpack Glance (`androidx.glance:glance-appwidget`) |
| Background | WorkManager (periodic + one-time work) |
| Storage | DataStore (Preferences) holding JSON via kotlinx.serialization |
| HTTP | OkHttp + kotlinx.serialization (no Retrofit needed for 1 endpoint) |
| Places search | Places SDK for Android, Autocomplete (New) |
| Secrets | `secrets-gradle-plugin` reads `MAPS_API_KEY` from `local.properties` into BuildConfig and the manifest |
| Time | `java.time`, zone `Asia/Jerusalem` everywhere |
| DI | Manual (one `AppContainer` object). No Hilt. |
| Tests | JUnit 5 or JUnit 4 + kotlinx-coroutines-test, MockWebServer |

Package name: `com.ori.commute` [ASSUMED].

## 2. Data models {#data-models}
```kotlin
@Serializable data class Place(
  val id: String,            // UUID
  val name: String,          // "Home", "Kid's school"
  val placeId: String,       // Google Place ID
  val address: String,
  val lat: Double, val lng: Double
)

@Serializable enum class LegType { DRIVE, TRAIN, BUS, TRANSIT_ANY, BUFFER }

@Serializable data class Leg(
  val id: String,
  val type: LegType,
  val fromPlaceId: String? = null,   // our Place.id; null for BUFFER
  val toPlaceId: String? = null,
  val minutes: Int = 0,              // BUFFER only
  val label: String = ""             // BUFFER label, e.g. "Drop off"
)

@Serializable data class ActiveWindow(
  val days: Set<java.time.DayOfWeek>, // default SUNDAY..THURSDAY
  val startMinute: Int,               // minutes after midnight
  val endMinute: Int
)

@Serializable data class Route(
  val id: String,                     // "work" | "home"
  val name: String,
  val legs: List<Leg>,
  val window: ActiveWindow
)

@Serializable data class Settings(
  val languageCode: String = "he",    // station/line names in Hebrew; "en" optional
  val dailyRequestCap: Int = 250,
  val refreshMinutes: Int = 15
)

// Output
@Serializable data class PlannedLeg(
  val legId: String, val type: LegType,
  val start: Instant, val end: Instant,
  val title: String,                  // "Drive to Kid's school", "Train 07:46"
  val lineName: String? = null,       // "125", "Israel Railways"
  val fromStop: String? = null, val toStop: String? = null,
  val headsign: String? = null,
  val waitBeforeMinutes: Int = 0,
  val walkMinutes: Int = 0            // walking inside a transit leg (PRD edge case: show it)
)
@Serializable data class Plan(
  val routeId: String, val leave: Instant, val arrive: Instant,
  val legs: List<PlannedLeg>, val computedAt: Instant
)
@Serializable data class PlanSnapshot(  // what the widget reads
  val routeId: String, val plans: List<Plan>,
  val computedAt: Instant, val status: Status, val message: String? = null
)
enum class Status { OK, STALE, OFFLINE, NO_SERVICE, ERROR, NO_KEY }
```
Instants are serialized as ISO-8601 strings (write a small `InstantSerializer`).

## 3. Google Routes API {#routes-api}
One endpoint for everything:
`POST https://routes.googleapis.com/directions/v2:computeRoutes`

Headers on every call:
```
Content-Type: application/json
X-Goog-Api-Key: <MAPS_API_KEY>
X-Goog-FieldMask: <see below>        # required, request only what is used
X-Android-Package: com.ori.commute   # needed because the key is Android-restricted
X-Android-Cert: <SHA-1 of signing cert, uppercase hex, no colons>
```
The SHA-1 is read at runtime from the app's own signing info (`PackageManager.getPackageInfo(..., GET_SIGNING_CERTIFICATES)`), so debug and release builds both work.

### 3.1 Drive leg(s)
Consecutive DRIVE legs are sent as one request with intermediates (Home → A → B) to save calls.
```json
{
  "origin":       { "placeId": "<Home placeId>" },
  "destination":  { "placeId": "<B placeId>" },
  "intermediates":[ { "placeId": "<A placeId>" } ],
  "travelMode": "DRIVE",
  "routingPreference": "TRAFFIC_AWARE",
  "departureTime": "2026-12-02T06:55:00+02:00",
  "languageCode": "he"
}
```
Field mask: `routes.duration,routes.legs.duration`
- Durations come back as strings like `"1234s"`. Parse to `Duration`.
- `departureTime` must be in the future. For "now", send now + 30 s.
- Buffers between drive legs (e.g. the 3 min drop-off) are added locally, not sent to Google.

### 3.2 Transit leg
```json
{
  "origin":      { "placeId": "<B placeId>" },
  "destination": { "placeId": "<C placeId>" },
  "travelMode": "TRANSIT",
  "departureTime": "2026-12-02T07:35:00+02:00",
  "computeAlternativeRoutes": true,
  "transitPreferences": {
    "allowedTravelModes": ["TRAIN", "RAIL"],     // TRAIN leg
    "routingPreference": "FEWER_TRANSFERS"
  },
  "languageCode": "he"
}
```
For a BUS leg use `"allowedTravelModes": ["BUS"]`. For TRANSIT_ANY omit `allowedTravelModes`.

Field mask:
```
routes.duration,routes.legs.duration,routes.legs.steps.travelMode,routes.legs.steps.staticDuration,routes.legs.steps.transitDetails
```
From each route, read the steps with `travelMode == "TRANSIT"`:
- `transitDetails.stopDetails.departureStop.name`, `.arrivalStop.name`
- `transitDetails.stopDetails.departureTime`, `.arrivalTime` (RFC 3339)
- `transitDetails.transitLine.nameShort` (bus line number), `.name`, `.vehicle.type`
- `transitDetails.headsign`

Reject an alternative if a TRAIN leg's vehicle type isn't a rail type (`HEAVY_RAIL`, `COMMUTER_TRAIN`, `RAIL`, `HIGH_SPEED_TRAIN`, `LONG_DISTANCE_TRAIN`) or a BUS leg's isn't `BUS`/`INTERCITY_BUS`/`TROLLEYBUS`. Walking steps inside a transit route count toward that leg's time.

Verify field names against the live API on the first run and record one real response per mode as a test fixture (→ See: docs/06-agent-harness.md#test-harness). [ASSUMED: field names match current Routes API v2 docs.]

## 4. Planning algorithm {#planning-algorithm}
Works for any route shape. Let `S` be the index of the first TRAIN/BUS/TRANSIT_ANY leg.

```
plan(route, now):
  if no scheduled leg: simulate everything from now → 1 plan

  // 1. Estimate the legs before S
  pre = drive time(legs before S, departure = now) + buffers before S
  earliest = now + pre

  // 2. Candidate departures for leg S
  cands = transit(leg S, departure = earliest).alternatives
  while distinct departures < 4 and queries < 3:
      cands += transit(leg S, departure = last departure + 1 min)
  keep distinct departures, sorted

  // 3. For each candidate (stop when 4 plans exist):
  leave = cand.departure - pre
  // refine traffic only for the first candidate (best plan): re-run drives with departure = leave
  if first candidate:
      pre' = drive time(legs before S, departure = leave) + buffers
      leave = cand.departure - pre'
  if leave < now: skip
  t = cand.arrival
  for each leg after S:
      BUFFER:      t += minutes
      DRIVE group: t += drive time(group, departure = t)
      TRANSIT:     pick the alternative with the earliest arrival among those departing >= t,
                   record wait = departure - t; t = arrival
  plan = Plan(leave, arrive = t, legs)

  // 4. Rank
  sort by arrive, then by leave descending; drop plans with the same arrive except the one that leaves latest
  return first 4
```
For the "To home" route, leg S is the bus at D, so `pre` is just the walk buffer, and the drive home is computed at the end with traffic for the actual arrival time at B.

If `cands` is empty: Status `NO_SERVICE`. Retry with departure = next day 05:00 and present the first plan with the message "No service now. First option:". If that day is also empty, try one more day (so Friday evening reaches Sunday), then give up with "No service found in the next two days."

Implementation notes (`planner/Planner.kt`):
- DRIVE legs separated only by BUFFER legs form one drive group = one Google request with intermediates.
- If the first candidate's refined leave time is already past, it is skipped and the later candidates use the refined drive estimate.
- Candidates are built in parallel batches of 4; building stops once 4 distinct-arrival plans exist.
- Transit alternatives whose vehicle types don't match the leg are dropped before anything else (`VehicleTypes`).

## 5. API budget {#api-budget}
Calls per refresh (To work): 1 drive + up to 3 train + up to 4 bus + 1 refine drive ≈ 9.
- Refreshes per window: windows total ~8.5 h at 15 min ≈ 34, plus 2 pre-departure refreshes ≈ 36.
- Worst case ≈ 320/day. **Reduce:** outside the 90 min before the window's typical leave time, refresh every 30 min. Expected ≈ 150–200/day, ~4,000/month on 22 workdays.
- Enforce `Settings.dailyRequestCap` (default 250). When reached, stop background refresh, keep the last snapshot, show "Daily limit reached".
- Count every request in DataStore keyed by date.
- [ASSUMED: Google's per-SKU free monthly usage covers this. Traffic-aware routing may bill under a higher SKU than basic routing. Ori must check current Maps Platform pricing and set a budget alert in Google Cloud Billing.]

## 6. Errors {#errors}
| Case | Behavior |
|---|---|
| No API key | Status `NO_KEY`, app shows setup steps |
| HTTP 403 | "API key rejected: check Routes API is enabled and the key restriction matches this app" |
| HTTP 429 / 5xx | Retry once after 2 s, then keep last snapshot as `STALE` |
| No network | `OFFLINE`, keep last snapshot |
| Empty routes | `NO_SERVICE` flow (→ §4) |

## 7. Security {#security}
- Key lives in `local.properties` (git-ignored) → BuildConfig. Never in source, never logged (OkHttp logging interceptor must redact `X-Goog-Api-Key`).
- Key restricted in Google Cloud to: Android apps (package + SHA-1 for debug and release) and APIs: Routes API, Places API (New).

## 8. Performance {#performance}
- All transit queries for one refresh run concurrently where independent (bus queries per candidate train in parallel, max 4 at once).
- OkHttp timeouts: connect 5 s, read 10 s.
