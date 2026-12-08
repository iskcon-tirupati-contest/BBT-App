# Phase 18 handoff: royal Staff Allocation redesign + past dates locked (app 2.5.0 / 23)

Builds on the uncommitted allocation work already in the tree (staff profiles, `/shifts/allocate`, migrations 011/012).

## What changed
- `app/.../AdminShiftsTab.kt` rewritten (UI only, same `/shifts/allocate` API):
  navy hero with lotus, glowing temple and mandala; sliding date pill (past dates show a lock and are view-only);
  Morning/Evening cards (sun turns, chosen card lifts with pointer); Stalls | Staff | Summary sliding tabs;
  3-column stall tiles (green 2+, amber 1, red 0, live dot on open shifts, staggered entrance);
  Stalls / Allocated / Unallocated strip (count-up); **Auto Allocate** (fills stalls below 2, home-stall staff first) and
  **Copy Yesterday** (fills empty stalls from yesterday's same shift) with a confirm list;
  full-screen **Allocate Staff** detail (slides in): stall card, shift switch, Assigned list with ×, Add Staff with search and
  All / Available / Worked already chips (busy people shown "At Stall X"), animated rows, Save with success burst, discard guard, back button.
- Backend `core-api.ts`: `/shifts/allocate` and `/shifts/members` refuse dates before today (IST) with 409 "Past dates are locked".
- New test `backend/test/allocation.test.mjs`.
- Version 2.5.0 (23).

## Please (Cursor): build and deploy only (the user tests personally)
1. `cd backend && npm install && npm test` — deploy only if all pass; otherwise report the failure.
2. `npm run build && npm run migrate && pm2 restart bbt-api && curl https://api.krishnacontest.org/health` (expect latest migration 012).
3. `./gradlew assembleRelease bundleRelease` (fix trivial compile errors only and list them); install the 2.5.0 APK; copy APK + AAB to `/home/radha/Desktop/BBT-Launch/`.
4. Commit everything on `main`: `Phase 18: staff profiles, allocation API, royal Staff Allocation UI, past dates locked (2.5.0)`. Do not push.
5. Report: test count, health output, build result, artifact paths, commit hash.
