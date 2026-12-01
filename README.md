# Commute Widget

Android home-screen widget that tells Ori when to leave and which train and bus to catch, for the trip home → A (kid) → B (station) → train → C → bus → D (work), and back. Uses live traffic and Israel Railways and bus schedules from the Google Routes API.

## Start
1. Copy `local.properties.example` to `local.properties` and add your Google Maps API key.
2. Open this folder in Claude Code and say: "Read CLAUDE.md and start phase 1."

Full specs are in `docs/`.

## Progress
- [x] Phase 1: scaffold (Gradle, version catalog, secrets plugin, AppContainer)
- [x] Phase 2: planner core with unit tests (`app/src/test/java/com/ori/commute/planner/`)
- [ ] Phase 3: Google client
- [ ] Phase 4: storage + editing UI
- [ ] Phase 5: Now screen
- [ ] Phase 6: widget + background
- [ ] Phase 7: on-device check
