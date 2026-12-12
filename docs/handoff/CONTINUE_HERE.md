# Continue here: state of work (12 Dec 2026)

Read this first in a new Claude thread. Everything below is **uncommitted on `main`** (last commit: `46aa258`, Phase 22, 2.9.0).
Rules from `CLAUDE.md` still apply: Claude writes code only; Cursor builds, tests, deploys and commits.

## 1. Done, waiting for Cursor: Phase 0 (app 2.9.1 / 30)
Handoff: `docs/handoff/CURSOR_P23.md`. Production `/health` still shows migration `014_payroll`, so none of this is deployed yet.

**Decision:** testing happens **in the live app on the live server**, using test places, ₹1 books, test accounts and live Razorpay at ₹1.
The staging server and the "BBT Test" build stay in the repo, unused, for after launch.

**Crash reporting (self-hosted):**
- `app/.../CrashReporter.kt`, `BbtApp.kt`, `LiveScreen.kt` hooks
- `backend/migrations/015_client_errors.sql`, `backend/src/client-errors.ts`
- Admin → Reports → **App errors** (`AdminReportsTab.kt`)
- Privacy policy section (`policies.ts`)
- Test: `test/client-errors.test.mjs`

**Other Phase 0 changes:**
- `/health` returns `environment` (`BBT_ENV`)
- App flavors `prod` / `staging` (`app/build.gradle.kts`): `app_name` and the API URL come from the flavor; `LiveApi.kt` uses `BuildConfig.API_BASE`. Cursor builds **prod only**.
- `MainActivity.kt` shows a "TEST SERVER" badge only on the staging flavor.

**Test data:** `backend/scripts/seed-test-data.mjs`
- Test Godown and Test Stall A/B/C
- TST-001…010 at ₹1, TST-099 at ₹3,000 (one EMI test)
- Accounts t_auditor, t_godown, t_manager_a/b, t_seller1…4

**Go-live reset:** `backend/src/golive-reset.ts`
- Dry run by default; `--confirm=GO-LIVE` to do the reset.
- Clears all transaction history; removes test data by name: places `^Test `, usernames `^t_`, SKUs `^TST-[0-9]+$`.
- Keeps real setup; current stock becomes the opening stock.
- Test: `test/zz-golive-reset.test.mjs` (runs last).

**Docs:**
- `docs/PRODUCTION_TEST_PLAN.md` (has a launch-day section)
- `docs/testing/TESTER_GUIDE.md`
- `docs/testing/bug-sheet-template.csv`
- `deploy/staging/*` (unused for now)

## 2. Also produced in this thread
- `docs/meeting/BBT-Data-Collection-Checklist.pdf` (copy on the Desktop): what to collect from the data team.
- Findings for the data load:
  - The stock import refuses places/books that already have stock, so corrections go through counts or adjustments.
  - There is no bulk import for books or staff; write a one-time loader once their files arrive.
  - Category and edition columns exist, but no screen fills them.
  - The book code (SKU) must be the same in every sheet.
- The weak admin password listed in `docs/BBT_COMPLETE_STATUS.md` should be changed, and that line removed.

## 3. DONE, waiting for Cursor: one "Books" section for admin (app 2.9.2 / 31)
App part written (not compiled); handoff `docs/handoff/CURSOR_P24.md`. The plan below is kept for reference.

Problem: book details are under More → Books & prices, barcodes under Inventory → Barcodes, and adding barcodes is slow.

### Backend: DONE (tsc passes, tests not run)
- `backend/src/books.ts` (`BooksApi`, registered in `main.ts`):
  - `GET /books/:id/detail` (admin/auditor) → `{ book, prices[], barcodes[{code, created_at, added_by, removable}], stock[{location_id, name, kind, quantity}] }`.
    `book` has `effective_price_paise`. `prices` lists the STANDARD history, newest first, with an `upcoming` flag. A catalogue ISBN shows as a barcode with `removable:false`.
  - `GET /books/inactive` (admin): switched-off titles, same shape as `/books`.
  - `POST /books/create` (admin, `requestId`): `{sku, title, language, isbn?, pricePaise?, barcode?}`, all or nothing.
    A duplicate SKU (any case) or a barcode already in use returns 409. A price is also written to `product_prices` from today.
- Existing, reused:
  - `GET /books` already returns `barcodes[]`, `godown_qty` and `stall_qty`.
  - `POST /barcodes` link, `POST /barcodes/unlink`, `GET /barcodes/:code`, `POST /barcodes/import`
  - `POST /books/update` (accepts `active`), `POST /books/price`
- Test: `backend/test/books.test.mjs` (written, not run).

### App: TO DO (rewrite `app/.../ui/screens/live/AdminBooksTab.kt`)
1. **List**
   - The search box is `ScanInput` (from `OnboardingTools.kt`, `autofocus=false`). Submitting a value with no spaces and a digit counts as a barcode:
     - Look it up locally in `book.barcodes` / ISBN, otherwise via `GET /barcodes/{code}`.
     - Found → open that book's page.
     - 404 → show a "New barcode X: tap the book it belongs to" banner; tapping a row links it (`/barcodes`).
   - Chips: All, No price, **No barcode**, In godown, Out of stock, **Switched off** (loads `/books/inactive`).
   - The row shows a barcode tag (`hasCode` = `barcodes` not empty, or ISBN not blank).
   - Hero adds "Barcodes x/y". Buttons: **Add barcodes** (fast mode), **Paste list** (dialog that posts SKU,barcode rows to `/barcodes/import`, with the result shown).
   - Refresh only the books with `session.books = rows(request("/books", session.token))`; no need for `refreshAll`.
2. **Book page** (tap a row; `BackHandler` closes it): loads `/books/{id}/detail`.
   - **Details:** edit with the existing `BookDialog` → `/books/update`; switch off/on with a confirm.
   - **Price:** current, upcoming and history; the existing `PriceDialog` → `/books/price`.
   - **Barcodes:** list; remove if removable (`/barcodes/unlink`); `ScanInput` to add (`/barcodes`).
   - **Stock:** each place and total.
3. **Fast barcode mode** (`BackHandler` exits and reloads books):
   - **Queue:** books with no barcode and no ISBN. "Only books in stock" is on by default. Order: `godown_qty` desc, `stall_qty` desc, then title. Take the list once when the mode opens.
   - **Layout:** a large card with title, language, SKU and stock; "Linked N · M left"; buttons **Scan** and **Skip**.
   - **Scanning:**
     - `ScanInput` with `autofocus=true` for USB/Bluetooth scanners.
     - Camera: `GmsBarcodeScanning.getClient(context).startScan()`.
     - "Open camera automatically" toggle: open the camera about 1.5 s after each new book appears, so the title can be read first. Cancelling the camera turns the toggle off.
   - **Linking:** a scan posts `/barcodes` for the current book. On success, count +1 and move to the next book. On a 409, stay on the same book; the message shows.
4. **Add book dialog:** add a Barcode field with a scan button. Save goes through `submit("/books/create", …requestId…)`, not the old `request("/books")`.
5. **Other changes:**
   - Shell title `AdminShell.kt`: "Books & prices" → "Books", subtitle "Details, prices, barcodes and stock".
   - `InventoryWorkspace.kt` line ~210: show the **Barcodes** section to the **godown keeper only** (admin now uses Books); Receive stays for admin and godown keeper.
   - `LiveSellTab.kt:218` message → "link it in Books (admin) or Inventory → Barcodes".
6. Bump `app/build.gradle.kts` to **2.9.2 / 31**.
7. Write `docs/handoff/CURSOR_P24.md` (npm test incl. `books.test.mjs`, deploy backend, `assembleProdRelease`/`bundleProdRelease`, commit "Phase 24: one Books section…"). Hand off.

**Helpers available** in package `com.iskcon.bbt.ui.screens.live`:
- Layout: `RoyalCard`, `RoyalHero`, `RoyalField`, `RoyalEmpty`, `KeyValue`, `RoyalTag(text, color, solid)`, `AdminChip`, `BookTile`, `SectionTitle`, `Muted`, `Muted2`
- Dates: `RoyalDateField`, `prettyDate`, `todayIst`
- Money: `formatRupees`, `rupeesToPaise` (internal, in `AdminShiftsTab`)
- Other: `Modifier.bouncyClick`, `newRequestId()`, `request(path, token, body?)`, `rows()`, `ApiError(status, body)` (its message carries the server text)
- `run {}` shows errors in `session.message` and returns early if `session.busy`.
- `submit(path, body)` refuses while `session.pending` is not empty.
- Colors: `Navy`, `Saffron`, `Gold`, `GoldSoft`, `Ivory`, `Success`, `Danger`.
