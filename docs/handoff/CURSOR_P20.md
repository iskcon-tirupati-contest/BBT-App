# Phase 20 handoff: Open / Close Shift with photo + GPS attendance (app 2.7.0 / 26)

## Rules (server clock, IST)
- Open Shift: from shift start until just before shift end. Not opened in that window = absent.
- Close Shift: from shift end until 23:59 IST the same day. Not closed by 23:59 = auto-closed and absent.
- Each person opens/closes their own shift with a live camera selfie (stall behind) + GPS. Fake GPS is refused;
  pinned stalls refuse fixes outside the radius. The photo is stamped (date, time, stall, GPS, name) bottom-right.
- First person to open also opens the stall shift. The last to close counts cash/UPI and closes the stall.
- A seller must have opened their own shift before selling. Only present people share sales credit / incentive.
- Server sweep every minute auto-closes forgotten shifts at 23:59 (counted cash 0, flagged `auto_closed`).

## What changed
- New migration `013_shift_attendance.sql` (shift_attendance table, stall latitude/longitude/geofence_m, shift_closings.closed_by nullable + auto_closed).
- New `backend/src/attendance.ts`: `GET /attendance/me`, `POST /attendance/checkin`, `POST /attendance/checkout`,
  `GET /attendance/expected/:shiftId`, `GET /attendance?date=`, `GET /attendance/photo/:id`, `POST /locations/pin`, `POST /attendance/sweep`.
  Shared `openShiftTx` / `closeShiftTx` (selling.ts `/shifts/close` now uses it). JSON body limit raised to 3 MB.
- `checkout.ts`: sale refused if the shift uses attendance and the seller has not opened it.
- `core-api.ts`: member replace keeps people who already opened; removing them is refused.
- `staff-insights.ts`: profile attendance now per person (plus hours worked). Privacy policy mentions shift photos and location.
- Tests: new `test/attendance.test.mjs`; `test/policies.test.mjs` updated; `run-local.sh` sets `ATTENDANCE_SWEEP=off` and a temp `PHOTO_DIR`.
- App: `ShiftAttendance.kt` (dashboard banner, camera, GPS, cash-count dialog), `AdminAttendance.kt` (Allocate → Attendance tab with
  IN/OUT photos), Stalls tab "Pin here" with radius, location permissions in the manifest. Version 2.7.0 (26).
- Note: the tree also has small uncommitted edits by Cursor in AdminStaffTab.kt, OnboardingTools.kt, onboarding.ts. Keep them.

## Please (Cursor): build and deploy only (the user tests personally)
1. `cd backend && npm install && npm test`: deploy only if all pass; otherwise report the failure.
2. On the server: `mkdir -p` the photo folder and set `PHOTO_DIR` in the pm2 env (suggest `/home/ubuntu/bbt-photos`, outside the deploy folder so rsync never deletes photos). Then
   `npm run build && npm run migrate && pm2 restart bbt-api --update-env && curl https://api.krishnacontest.org/health` (expect migration 013).
   If nginx has `client_max_body_size` below 4m, raise it to 4m for the API.
3. `./gradlew assembleRelease bundleRelease` (fix trivial compile errors only and list them); install the 2.7.0 APK; copy APK + AAB to `/home/radha/Desktop/BBT-Launch/`.
4. Commit everything on `main`: `Phase 20: Open/Close Shift with photo + GPS attendance, 23:59 auto-close (2.7.0)`. Do not push.
5. Report: test count, health output, build result, artifact paths, commit hash.
