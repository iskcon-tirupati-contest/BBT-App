# Cursor handoff: Phase 6 (barcode unlink + GT pilot runbook)

**Author:** Claude. Backend type-check passes. The new test and the Kotlin aren't run or compiled yet.
**App version:** 1.7.1 (versionCode 10). **No migration.**

## What changed
- `POST /barcodes/unlink {requestId, code}` (admin or godown keeper) removes a wrongly linked barcode. It returns 404 if the code isn't linked, or if it only comes from a catalogue ISBN. One new test in `onboarding.test.mjs`.
- Android: Inventory → Barcodes. Scanning an already-linked code now offers **"Wrong book? Unlink this barcode"**.
- `docs/PILOT_GT.md`: the runbook for the GT pilot (no code).

## Steps
1. `cd backend && npm test` → expect 39/39.
2. `./gradlew clean testDebugUnitTest assembleDebug assembleRelease`. Fix only mechanical errors and list them.
3. Commit (include docs/PILOT_GT.md), push, deploy the backend (no migration; keep the Razorpay env with `--update-env`), and check health.
4. **Clean up the Phase 5 test link:** as bbt_admin on 1.7.1, open Inventory → Barcodes, type `BBTTESTSCAN001` → it shows "already RAMAYANAM (hard)" → tap **Unlink**. Coverage goes back down by 1. Then type it again → it should now say "New barcode…", so tap **Clear selection** and don't link it.
5. If the Razorpay test from the earlier prompt hasn't been reported yet, report its results now: the QR screen, cancel, and whether a test payment was possible.
6. Report: tests, build, health, the unlink result with a screenshot.
