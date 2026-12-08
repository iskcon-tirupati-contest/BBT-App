# Phase 19 handoff: new admin nav bar, compact Allocate Staff, Staff Directory profiles (app 2.6.0 / 24)

Also includes the uncommitted P18 follow-up ("This Stall" chip renamed "Worked already", available staff only).

## What changed
- `AdminShell.kt`: edge-to-edge navy bottom bar with rounded top corners and a raised gold **Allocate** disc in the middle.
  Tabs are now Home • Inventory • **Allocate** • Reports • More. Staff moved under More (chips: Staff, Books, Stalls, Profile).
  The bar hides while a stall's Allocate Staff page is open. Status messages clear after 5 s.
- `AdminShiftsTab.kt` (Allocate Staff detail, UI only): stall name and status in the top bar; slim Morning/Evening switch;
  assigned people as one chip row with a 2-per-stall progress bar; search and filters pinned while the list scrolls;
  **Available** is the default filter; "Worked here" tag on candidates; Save/Undo bar slides up only after a change.
- New `AdminStaffProfile.kt` + `AdminStaffTab.kt`: Staff Directory (royal list with Active/Sellers/Managers/Inactive/All filters)
  → profile (days worked, attendance %, own sales, incentives, sales-per-day bar graph, attendance strip, stalls worked,
  upcoming and recent shifts, personal details, documents) → Edit details. No shift assignment here.
- Backend: new `src/staff-insights.ts` (`GET /staff/:id/history?days=7..365`, admin/auditor only), registered in `main.ts`.
  No migration.
- New test `backend/test/staff-history.test.mjs`.
- Version 2.6.0 (24).

## Please (Cursor): build and deploy only (the user tests personally)
1. `cd backend && npm install && npm test`: deploy only if all pass; otherwise report the failure.
2. `npm run build && pm2 restart bbt-api && curl https://api.krishnacontest.org/health` (latest migration is still 012).
3. `./gradlew assembleRelease bundleRelease` (fix trivial compile errors only and list them); install the 2.6.0 APK; copy APK + AAB to `/home/radha/Desktop/BBT-Launch/`.
4. Commit everything on `main`: `Phase 19: centre Allocate nav, compact allocation, Staff Directory profiles (2.6.0)`. Do not push.
5. Report: test count, health output, build result, artifact paths, commit hash.
