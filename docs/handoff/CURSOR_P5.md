# Cursor handoff: Phase 5 (barcode onboarding, staff bulk add, UPI review)

**Author:** Claude. Backend type-check passes. The new tests and the Kotlin are not run or compiled yet.
**App version:** 1.7.0 (versionCode 9). **No migration.**

## Why
Production has 1,221 books and **none has an ISBN**, so scanning found nothing. This phase gives godown keepers and admin a fast way to make stocked books scannable.

## What changed
### Backend: `src/onboarding.ts` (new `OnboardingApi`, registered **before** `CheckoutApi` so `barcodes/coverage` isn't captured by `barcodes/:code`)
- `POST /barcodes/import {requestId, rows:[{sku, code}]}` (admin, up to 5000 rows). Each row is applied independently and returns `{linked, already, skipped:[{line, sku, code, reason}]}`.
- `GET /barcodes/coverage` (admin, auditor, godown keeper): counts, plus the stocked titles still without a barcode, sorted by units.
- `POST /staff/import {requestId, rows:[{username, password, role, displayName?, employeeCode?, locations}]}` (admin, up to 200 rows).
  - All-or-nothing: if any row is invalid, it returns `{ok:false, errors:[{line, username, reason}]}` and creates nothing.
  - `locations` are matched by name (case-insensitive), separated by `;`.
  - Passwords are never echoed back or stored in the operation log.
- `test/onboarding.test.mjs` (new, 4 tests).

### Android
- `OnboardingTools.kt` (new):
  - `ScanInput`: a shared scanner/typing field plus camera button. The sell screen now uses it.
  - `BarcodesSection`: **Inventory → Barcodes**, for godown keeper and admin.
    - Shows coverage.
    - Tap a title in "Stocked titles without a barcode", then scan → it's linked.
    - Or scan first, then search the title → Link.
    - Admin can paste "SKU, barcode" rows from a spreadsheet.
  - `StaffBulkImport`: **Staff tab → Bulk add staff → Paste from spreadsheet** (columns: username, password, role, display name, employee code, locations).
- `AdminReportsTab.kt`: new **UPI review** report (Razorpay payments that couldn't become a sale).
- `InventoryWorkspace.kt`, `LiveSession.kt` (`InventorySection.Barcodes`), `AdminStaffTab.kt`, `LiveSellTab.kt` (uses `ScanInput`).

## 1. Backend tests
```bash
cd /home/radha/BBT-Application/backend && npm test
```
Expected: 38/38 pass (34 + 4). If something fails, send the assertion and the API log tail. Don't edit tests.

## 2. Android build
```bash
./gradlew clean testDebugUnitTest assembleDebug assembleRelease
```
Fix only mechanical compile errors and list each fix.

## 3. Commit, push, deploy backend (no migration)
```bash
git add -A app backend docs/handoff/CURSOR_P5.md
git commit -m "Phase 5: barcode onboarding (scan-to-link, bulk import, coverage), bulk staff import, UPI review report"
git push origin main
# server: pull, npm ci, build, migrate (no-op), pm2 restart bbt-api --update-env, health
```
Keep any Razorpay env vars that were set earlier (use `--update-env` only if they're in the PM2 env).

## 4. Install 1.7.0 and check manually
1. **bbt_admin → Inventory → Barcodes:**
   - The coverage card shows "0 of N stocked titles can be scanned".
   - The missing list shows titles sorted by units.
   - Tap one title, then use the camera to scan **that physical book's** barcode → "Linked …", and coverage goes up by 1.
   - Only link real books you have in hand. A wrong link sells the wrong book.
2. **seller_gt → Sell:** scan the same book → it's added to the cart. Clear the cart; no sale.
3. **Staff → Bulk add → paste a test row** like `bulk_test_1, BulkTestPass123!, seller, Bulk Test, , GT`:
   - Check and create → "Created 1".
   - Paste the same row again → "Nothing created … username already exists".
   - Then deactivate bulk_test_1.
4. **More → Reports → UPI review** loads ("Nothing to review").
5. As a godown keeper (if a test login exists): Inventory shows Barcodes; the bulk import section is hidden.

## Report back to Claude
Tests, build/fixes, health, check results with screenshots (Barcodes section, the scan after linking, the bulk staff result).
