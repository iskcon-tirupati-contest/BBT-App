# Phase 20.1 hotfix: "Location not found" on Open Shift (app 2.7.1 / 27)

## Cause
The camera screen asked the GPS chip for one fix (25 s timeout) and never used mobile-network / Wi-Fi location.
Indoors or under a stall roof GPS returns nothing, so Open Shift stayed blocked even with GPS on.

## What changed (app only, no backend change)
- `ShiftAttendance.kt`: `startLocationWatch` listens to fused + GPS + network providers continuously while the camera is open,
  seeds with a last-known fix under 2 minutes old, and keeps the most accurate real (non-mock) fix. `currentFix` (used by
  Stalls → Pin here) now uses the same watch and waits up to 20 s for ±30 m.
- Status chip is tappable: opens Location settings when Location is off, re-asks for Precise location when only
  approximate was granted, otherwise restarts the search. After 20 s with no fix it says "Still searching…".
- Version 2.7.1 (27).

## Please (Cursor): build only
1. `./gradlew assembleRelease bundleRelease` (fix trivial compile errors only and list them); install the 2.7.1 APK; copy APK + AAB to `/home/radha/Desktop/BBT-Launch/`.
2. Commit on `main`: `Fix Open Shift location: live fused/GPS/network watch (2.7.1)`. Do not push.
3. Report: build result, artifact paths, commit hash.
