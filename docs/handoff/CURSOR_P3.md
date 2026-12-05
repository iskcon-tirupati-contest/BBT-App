# Cursor handoff: Phase 3 (sale void + admin reports)

**Author:** Claude. Backend type-check passes. The new tests and the Kotlin are not run or compiled yet; Cursor does that first.
**App version:** 1.5.0 (versionCode 7). **New migration:** `006_sale_void.sql` (additive only).

## What changed
### Backend
- `migrations/006_sale_void.sql` adds `sales.voided_at`, `voided_by` and `void_reason` (with a consistency CHECK), the view `live_sales` (sales that are not voided) and the index `sales_location_created_idx`.
- `src/main.ts`: every money and book total now reads `live_sales`: shift share and incentive, shift close expected cash/UPI, seller dashboard and seller performance. `/sales/mine` and `/sales/:id` return `voidedAt` and `voidReason`.
- `src/sales.ts` (new `SalesApi`):
  - `POST /sales/void {requestId, saleId, reason}` voids a whole sale. Allowed for the seller who rang it, a stall manager of that stall, or admin. Only while the shift is **open**. Stock comes back as `sale_void` movements.
  - `GET /reports/sales-summary?from&to[&locationId]` (admin/auditor, up to 92 days): totals, rows by day × stall, and the top 50 titles.
  - `GET /reports/stock-value` (admin/auditor): units and value at today's price per location, plus unpriced units.
  - `GET /reports/low-stock?locationId&threshold=3`: titles sold in the last 30 days that are at or below the threshold at the stall, with godown quantity. Admin, auditor and godown keeper can see any stall; stall staff only their own (locationId required).
  - `GET /reports/cash-differences?from&to[&locationId][&onlyMismatch=true]` (admin/auditor): shift closings with cash and UPI differences.
- `test/sales.test.mjs` (new, 7 tests).

### Android
- `LiveReportsTab.kt`: Sales history marks voided sales. Sale detail has **Void this sale**, which asks for a reason and shows the refund amount. It appears only while the sale's shift is open.
- `AdminReportsTab.kt` (new), opened from **More → Reports** in the admin app: Sales, Stock value, Low stock and Cash differences.
- `AdminShell.kt`, `LiveSession.kt` (`AdminTab.Reports`), `LiveScreen.kt` (wiring).

## 1. Backend tests
```bash
cd /home/radha/BBT-Application/backend && npm test
```
Expected: 28/28 pass (21 existing + 7 new). If something fails, send Claude the failing assertion and the API log tail. Don't edit the tests.

## 2. Android build
```bash
cd /home/radha/BBT-Application
./gradlew clean testDebugUnitTest assembleDebug assembleRelease
```
Fix only mechanical compile errors and list each fix. For anything else, stop and send Claude the errors.

## 3. Commit, push, deploy backend (migration 006)
```bash
git add -A app backend docs/handoff/CURSOR_P3.md
git commit -m "Phase 3: sale void (open shift), live_sales totals, admin reports (sales, stock value, low stock, cash differences)"
git push origin main
# server: back up first because this phase has a migration
ssh -i /home/radha/Documents/BBT-App.pem ubuntu@13.205.45.65
pg_dump -Fc "$DATABASE_URL" > ~/bbt_pre_006_$(date +%F).dump   # use the same method as the 005 backup
cd /home/ubuntu/apps/bbt-app && git pull --ff-only && cd backend && npm ci && npm run build && npm run migrate && pm2 restart bbt-api
curl -sS https://api.krishnacontest.org/health
```
After the deploy, check that `schema_migrations` lists 001–006 and that stockUnits are unchanged (godown 186528, stall 8282, unless real activity happened since).

## 4. Install 1.5.0 and check manually (read-only on production; no test sales)
1. **bbt_admin → More → Reports:**
   - Sales (This month) loads totals and rows by day and stall.
   - Stock value: the totals across locations should match stockUnits.
   - Low stock (All stalls, threshold 3) loads.
   - Cash differences (This month) loads with the checkbox on and off.
2. **seller_gt → Reports → Sales history → Load:** the list loads. Open a sale: with its shift closed, it shows "Shift closed: this sale can no longer be voided". **Don't void a real sale.**
3. Void flow on the phone: only if a non-production test stall and shift already exist. Otherwise skip it; the backend tests cover it.
4. Logout and login still work.

## Report back to Claude
The test summary, build result, compile fixes, the migration and health output, and the results of checks 1–4, with screenshots of anything wrong.
