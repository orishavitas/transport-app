# Commute Widget: instructions for Claude Code

Personal Android app (Kotlin, Compose, Glance widget) that plans Ori's car → train → bus commute with the Google Routes API.

## Read first, in this order
1. `docs/06-agent-harness.md`: setup, build order, tests, rules
2. `docs/01-product-brief.md`: what and why
3. `docs/02-prd.md`: requirements and acceptance criteria
4. `docs/03-tech-specs.md`: stack, data models, API calls, planning algorithm, API budget
5. `docs/04-design-guide.md`: widget and screen layouts, colors, copy
6. `docs/05-system-architecture.md`: packages, data flow, refresh scheduling

## Working rules
- Build in the phases listed in `docs/06-agent-harness.md#build-order`. Finish and test each phase before the next.
- Write the planner as pure Kotlin with unit tests before touching the Google client or UI.
- The API key comes only from `local.properties` (`MAPS_API_KEY`). Never commit it, log it or hard-code it.
- Always send `X-Goog-FieldMask`. Count every Routes API call against the daily cap.
- If the live API response differs from `docs/03-tech-specs.md`, follow the real response and update the doc in the same commit.
- Don't commit real addresses. Use "Home", "Place A" etc. in fixtures.
- Ask Ori before adding a paid service, a new Google API, or a backend.

## Commands
```bash
./gradlew assembleDebug
./gradlew installDebug
./gradlew testDebugUnitTest
./gradlew signingReport    # SHA-1 for the API key restriction
```
