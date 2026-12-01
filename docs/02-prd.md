<!-- KICKSTART_FILE: prd | PROJECT: Commute Widget | VERSION: 1.0 -->
# PRD: Commute Widget

## 1. Concepts {#concepts}
- **Place**: a saved location with a name (e.g. "Home", "Kid's school", "Station parking") plus the Google Place ID, address and lat/lng it was picked from.
- **Route**: an ordered list of legs for one direction. v1 has two routes: **To work** and **To home**.
- **Leg**: one of
  - `DRIVE` from place X to place Y (live traffic)
  - `TRAIN` from place X (station) to place Y (station)
  - `BUS` from place X to place Y
  - `BUFFER` a fixed number of minutes (parking, walking to the platform, dropping the kid off)
- **Plan**: one concrete trip, with a leave time, each leg's start and end, the train and bus details, and the arrival time.
- **Best plan**: the plan with the earliest arrival whose leave time is still in the future. If two plans arrive at the same time, the one that leaves later wins.

## 2. Default routes {#default-routes}
To work:
1. DRIVE Home → A (kid drop-off)
2. BUFFER "Drop off" 3 min [ASSUMED]
3. DRIVE A → B (station parking)
4. BUFFER "Park and walk to platform" 7 min [ASSUMED]
5. TRAIN B → C
6. BUFFER "Transfer to bus stop" 4 min [ASSUMED]
7. BUS C → D
8. BUFFER "Walk to office" 0 min (the transit leg already includes walking)

To home: BUS D → C, BUFFER 4, TRAIN C → B, BUFFER "Walk to car" 5, DRIVE B → Home. An optional DRIVE B → A → Home is available if he picks up the kid (toggle per route).

## 3. Functional requirements {#functional-requirements}

### FR-1 Places
- FR-1.1 Add a place by searching an address with Google Places Autocomplete. Hebrew and English input both work.
- FR-1.2 Rename and delete places. A place used in a route can't be deleted until it's removed from the route.
- FR-1.3 Up to 20 places.

### FR-2 Routes
- FR-2.1 Two routes (To work, To home), each editable: add, remove and reorder legs, pick the places for each leg, set buffer minutes.
- FR-2.2 Validation: each leg starts where the previous one ended (BUFFER legs don't change location). Show an inline error on the leg that breaks the chain.
- FR-2.3 Each route has an active window, defaulting to To work 05:30–10:00 and To home 14:00–20:00, Sunday–Thursday [ASSUMED]. Outside both windows the widget shows the route whose window starts next.
- FR-2.4 Transit mode per TRAIN or BUS leg: "Train only" or "Bus only" (default). A combined "Let Google choose" mode that merges TRAIN+BUS into one transit leg B → D is an option.

### FR-3 Planning
- FR-3.1 Produce up to 4 plans for the active route, starting from now.
- FR-3.2 Driving uses live traffic at the time the leg would actually start.
- FR-3.3 Transit legs use departure times returned by Google for that exact time and date.
- FR-3.4 Algorithm: → See: docs/03-tech-specs.md#planning-algorithm
- FR-3.5 If no plan exists (e.g. Shabbat, or after the last train), say so and show the first plan of the next service day.

### FR-4 Widget
- FR-4.1 Sizes: 2×2 compact (countdown + leave time + arrival) and 4×2 full (adds train and bus rows).
- FR-4.2 Content of the full widget: countdown "Leave in 12 min", leave time, a train row (time, from station → to station), a bus row (line, time, stop), arrival time, and "Updated 07:00".
- FR-4.3 Tapping the widget body opens the app. A refresh button refreshes right away.
- FR-4.4 When the leave time is under 5 minutes away, the countdown turns to the warning color.
- FR-4.5 When data is older than 20 minutes, "Updated" turns to the warning color.

### FR-5 App screens
- FR-5.1 Home: the best plan in detail plus 3 later options, with a direction switch.
- FR-5.2 Places screen, Route editor screen, Settings (API key status, language for station names: Hebrew or English, refresh interval).
- FR-5.3 From a plan, "Open in Google Maps" opens the first leg in Google Maps navigation.

### FR-6 Refresh
- FR-6.1 Inside an active window: refresh every 15 minutes, and also 20 minutes and 7 minutes before the current best leave time.
- FR-6.2 Outside windows: no background API calls. The widget shows the next window's first plan, computed once when the window is 60 minutes away.
- FR-6.3 Manual refresh is always allowed but limited to once per 30 seconds.

## 4. User stories and acceptance criteria {#user-stories}
- **US-1** As Ori, I glance at the widget in the morning and see when to leave.
  AC: within an active window the widget shows a countdown, leave time and arrival, and the data is under 15 min old.
- **US-2** I change which station I park at.
  AC: after editing leg 3 to a different place B2, the next refresh plans with B2 and the train leg starts from B2.
- **US-3** Traffic is heavy.
  AC: if the drive gets longer and the planned train becomes impossible, the next refresh recommends a later train and the countdown changes.
- **US-4** It's Saturday.
  AC: the widget shows "No trains until Saturday night" (or the first plan available), not an error.
- **US-5** I'm offline.
  AC: the widget keeps the last plan, marks it stale, and shows "Offline".

## 5. Non-functional requirements {#non-functional}
- Cold refresh (all API calls) finishes in under 6 seconds on 4G.
- No more than 250 Routes API requests per day (hard cap, configurable) in normal use. → See: docs/03-tech-specs.md#api-budget
- The API key is never logged and never committed to git.
- Works with Android's battery saver; uses WorkManager, not a foreground service.

## 6. Edge cases {#edge-cases}
- Google returns a transit route that uses a different mode than requested (e.g. a bus for a TRAIN leg): discard that alternative.
- Transit route includes extra walking beyond 15 min: keep it, but show the walking in the plan.
- Train delays: v1 uses Google's data as returned (Google includes real-time data for some Israeli agencies). Don't claim delays are live unless the response says so.
- Leaving time already passed while the screen was open: drop that plan on the next tick (every 30 s in-app).
- Clock change (Israel DST): use `java.time` with zone `Asia/Jerusalem` everywhere.
