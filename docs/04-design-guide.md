<!-- KICKSTART_FILE: design-guide | PROJECT: Commute Widget | VERSION: 1.0 -->
# Design Guide: Commute Widget

## 1. Visual language {#visual-language}
Calm and glanceable, like a station departure board. One big number (the countdown), everything else quiet.

| Token | Light | Dark | Use |
|---|---|---|---|
| bg | #E9EEF2 | #121A22 | App background |
| surface | #FFFFFF | #1B2631 | Widget and cards |
| ink | #16222E | #E6EDF3 | Main text |
| muted | #5B6B7A | #93A3B3 | Secondary text |
| car | #2F6FDB | #6B9BF0 | Drive legs |
| train | #138A64 | #3CC495 | Train legs |
| bus | #C98A00 | #F0B429 | Bus legs |
| walk | #8A97A4 | #6E7D8B | Buffers and walking |
| warn | #C2412D | #F07A62 | Leave < 5 min, stale data |

Type: Barlow Condensed for the countdown and times, Barlow for text (bundle both from Google Fonts as `res/font`). Glance can't load custom fonts, so the widget uses the system font with a bold weight for the countdown. Times use tabular figures in the app.

Support light and dark mode, and Material You dynamic color is **off** (leg colors must stay consistent).

## 2. Widget layouts {#widget}
### 4×2 (main)
```
┌───────────────────────────────────────┐
│ 12 min              Leave 07:12   ⟳   │
│ ▬▬▬▬▬▬▬ ▬▬ ┆ ▬▬▬▬▬▬▬▬▬ ┆ ▬▬▬▬▬           │  ← leg strip (car | train | bus), dashed = wait
│ ● Train 07:46  Station B → Station C   │
│ ● Bus 125  08:25  Stop at C            │
│ Arrive 08:45            Updated 07:00 │
└───────────────────────────────────────┘
```
### 2×2 (compact)
```
┌─────────────────┐
│ 12 min          │
│ Leave 07:12     │
│ Arrive 08:45    │
│ Updated 07:00   │
└─────────────────┘
```
- The leg strip in Glance: a `Row` of colored `Box`es with `GlanceModifier.defaultWeight()` proportional widths approximated by weights (integer minutes). Waits are a muted box.
- Countdown text: "12 min", "1 h 05 min", or "Leave now" (warn color).
- Status replaces the train/bus rows when not OK: "No trains until Saturday night", "Offline, showing 06:45 data", "Set up your route in the app".
- RTL: station names may be Hebrew. Use start/end alignment, not left/right, and let Glance handle bidi.
- Minimum touch target for the refresh button: 48 dp.

## 3. App screens {#screens}
1. **Now** (start screen): direction switch (To work / To home), best plan as a large card (same content as the widget plus every leg with times and waits), then "Later options" as 3 compact rows (leave, arrive, mini strip). "Open in Google Maps" button. Pull to refresh.
2. **Places**: list of saved places, "Add place" opens Places Autocomplete. Swipe or long-press to rename/delete.
3. **Route editor**: one tab per direction. Each leg is a row with a colored side bar by type, the type, from/to place pickers (or minutes for buffers). Drag handle to reorder. "Add leg" at the bottom. Inline error if the chain breaks (FR-2.2). Window editor (days + start/end time).
4. **Settings**: API key status (OK / missing / rejected) with a "Test key" button, station name language, refresh interval, daily request count "84 of 250 today".

## 4. Copy {#copy}
Plain, short, sentence case. Examples: "Leave in 12 min", "Arrive 08:45", "Train from <station B>", "Bus 125", "Wait 6 min", "Updated 07:00", "No connection found for this route. Check that each leg starts where the last one ended."

## 5. Accessibility {#accessibility}
- Widget content description: "Leave in 12 minutes at 7:12. Train 7:46. Bus 125 at 8:25. Arrive 8:45."
- Colors are never the only signal: every leg row has a text label.
- Contrast AA in both themes.
