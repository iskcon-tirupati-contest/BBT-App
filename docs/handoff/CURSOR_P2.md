# Cursor handoff: Phase 2 (Android inventory screens + godown keeper app)

**Author:** Claude. Backend type-check passed. Kotlin has **not** been compiled; Cursor builds it first.
**App version:** 1.4.0 (versionCode 6).

## What changed
### Backend
- `GET /locations/directory` lists every active location (`id`, `name`, `kind`) to any logged-in user, so stall staff can find the godown when sending a return. One new assertion in `inventory.test.mjs`.

### Android
| File | Change |
|------|--------|
| `live/InventoryWorkspace.kt` (new) | Shared inventory screens with sections **Stock · Receive · Dispatch · Challans · Counts · Ledger**, plus the reusable `BookLinePicker`, `ChallanCard` and `istTime()`. |
| `live/GodownShell.kt` (new) | `godown_manager` users now get their own screen (inventory workspace + logout) instead of the seller POS. |
| `live/AdminShell.kt` | The bottom-nav "Stock" tab is renamed "Inventory" and opens `InventoryWorkspace`. |
| `live/LiveStockTab.kt` | Rewritten. Stall staff see incoming challans as cards (receive all, or report a shortage with per-title arrived quantities), can send returns to the godown, see outgoing returns awaiting the godown, and see a list of recent challans. |
| `live/LiveScreen.kt` | Routes `godown_manager` to `GodownShell`, loads `/locations/directory` on refresh, and updates the `StockTab` wiring. |
| `live/LiveSession.kt` | Adds inventory state (section, directory, counts, ledger) and helpers (`workLocations`, `stockAt`, `locationName`, `isGodownKeeper`). |
| **Removed** | The legacy Room prototype is gone: `ui/navigation`, `ui/screens/{seller,role,admin,splash}`, `ui/components`, `data/`, `domain/`, `src/test`, `schemas/`. The Room and KSP dependencies are removed from `app/build.gradle.kts`. `BbtApp` is now an empty `Application`. |

## 1. Backend tests
```bash
cd /home/radha/BBT-Application/backend && npm test
```
Expected: 21/21 pass.

## 2. Android build
```bash
cd /home/radha/BBT-Application
./gradlew clean testDebugUnitTest assembleDebug assembleRelease
```
- If Kotlin compile errors appear, fix only obvious mechanical issues (a missing import, a type mismatch) and list every fix in your report. If something isn't mechanical, stop and send Claude the errors.
- `libs.versions.toml` still declares Room/KSP entries. That's harmless; leave it.

## 3. Commit, push, deploy backend
```bash
git add -A app backend docs/handoff/CURSOR_P2.md
git commit -m "Phase 2: Android inventory workspace, godown keeper shell, stall challans/returns; remove Room prototype"
git push origin main
# server
ssh -i /home/radha/Documents/BBT-App.pem ubuntu@13.205.45.65
cd /home/ubuntu/apps/bbt-app && git pull --ff-only && cd backend && npm ci && npm run build && npm run migrate && pm2 restart bbt-api
curl -sS https://api.krishnacontest.org/health
```
There's no new migration (`migrate` is a no-op).

## 4. Install 1.4.0 on the test phone and check manually
Use **test-only data**. Create a temporary godown keeper account and **don't create production sales**. Use real stock moves only if the admin intends them; otherwise check that screens load and stop before submitting.
1. **bbt_admin → Inventory tab:** all six sections render. Stock filters work. Dispatch shows BBT MAIN as the source and the 15 stalls as destinations. The Ledger for any book at BBT MAIN shows "Includes N units of opening stock…" with no movements, because the opening stock was imported before the ledger existed.
2. **Counts:** Start a count at a stall, enter one title with a quantity equal to its system quantity, then **Cancel count**. This must not change stock.
3. **Godown keeper:** create `godown_test` (role `godown_manager`, location BBT MAIN, password of 12+ characters) from the web portal or the API. Log in on the phone. It must open the godown screen, not the seller POS. Afterwards, deactivate `godown_test` from the admin Staff tab.
4. **seller_gt → Stock tab:** the incoming challans section is empty, Available stock lists GT's books, and "Start a return" opens the picker. Press **Cancel** and don't send anything.
5. Logout and login still work. A session persists across an app restart.

## Report back to Claude
- The test summary, build result and any compile fixes you made.
- Results of checks 1–5. Include screenshots of anything that looks wrong.
