<!-- KICKSTART_FILE: product-brief | PROJECT: Commute Widget | VERSION: 1.0 -->
# Product Brief: Commute Widget

## Problem {#problem}
Ori's commute has four legs and two transfers: drive from home to point A (drop off his kid), drive on to point B (the train station and its parking), take an Israel Railways train to point C, then a bus to point D (work). The trip home runs the same legs in reverse. Google Maps can plan each part separately, but nothing combines live traffic, the train timetable and the bus timetable into one answer: **when do I leave, and which train and bus do I catch?**

## User {#users}
One user, Ori, on an Android phone. It's a personal tool and won't be published to the Play Store. It's installed from a debug or release APK.

## Value {#value-prop}
One glance at the home-screen widget gives:
- How long until he has to leave (countdown) and the exact leave time
- Which train (departure time, station) and which bus (line number, departure time)
- The arrival time at the destination
- When the data was last refreshed

## Success Metrics {#success-metrics}
- The widget answer is never more than 15 minutes old during commute hours.
- The recommended leave time gets him onto the recommended train in at least 9 of 10 trips (checked by Ori over two weeks).
- Total Google Maps API cost stays inside Google's free monthly usage. → See: docs/03-tech-specs.md#api-budget

## Constraints {#constraints}
- Data comes from the Google Maps Platform Routes API (live traffic for driving, Israel Railways and bus schedules for transit). Ori brings his own API key.
- No backend server. The app calls Google directly.
- Israel work week: Sunday to Thursday. Trains don't run on Shabbat, so Friday evening and Saturday should show "No trains" instead of an error.
- Android 8.0+ (minSdk 26).

## Out of Scope (v1) {#out-of-scope}
- iPhone, a web version, multiple users, accounts
- Turn-by-turn navigation (a tap can open Google Maps for that)
- Buying tickets or Rav-Kav
- Official Israel Railways or Ministry of Transport real-time APIs (possible v2, → See: docs/05-system-architecture.md#future)
