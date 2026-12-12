# Phase 24 handoff: one Books section for admin (app 2.9.2 / 31)

Builds on Phase 0 (`CURSOR_P23.md`, 2.9.1 / 30). If P23 has not been deployed and committed yet, do P23 first, or do both
together (same steps below; the backend test run covers both).

## What changed
**Backend** (new, tsc passed, tests not run yet)
- `backend/src/books.ts` (`BooksApi`, registered in `main.ts`):
  - `GET /books/:id/detail` (admin/auditor): book, STANDARD price history (`upcoming` flag), barcodes (catalogue ISBN shown as `removable:false`), stock per place.
  - `GET /books/inactive` (admin): switched-off titles.
  - `POST /books/create` (admin, `requestId`): title + optional price (from today) + optional barcode, all or nothing; 409 on duplicate SKU or barcode in use.
- Test: `backend/test/books.test.mjs`.

**App** (written, not compiled)
- `AdminBooksTab.kt` rewritten. Admin → More → **Books**:
  - List: search box doubles as a scan box (USB/Bluetooth scanner or camera). A known barcode opens the book; an unknown one shows
    "New barcode X: tap the book it belongs to" and the tapped row gets linked. Chips: All, No price, No barcode, In godown,
    Out of stock, Switched off. Hero shows "Barcodes x/y". Buttons **Add barcodes** (fast mode) and **Paste list** (SKU, barcode → `/barcodes/import`).
  - Book page (tap a row; Back closes): details (edit, switch off/on with confirm), price (current, upcoming, history, change),
    barcodes (list, remove, scan to add), stock per place with total.
  - Fast barcode mode: queue of books with no barcode/ISBN ("Only books in stock" on by default), sorted godown qty, stall qty, title.
    Big card + Scan / Skip; scanner field has focus; optional "Open camera automatically" (1.5 s after each book; cancelling the camera turns it off).
    A 409 keeps the same book and shows the message.
  - Add book dialog has a Barcode field with a camera button; saves through `/books/create`.
- `AdminShell.kt`: title "Books", subtitle "Details, prices, barcodes and stock".
- `InventoryWorkspace.kt`: Inventory → Barcodes now shows for the **godown keeper only**; Receive unchanged (admin + godown keeper).
- `LiveSellTab.kt`: unknown-barcode message now says "link it in Books (admin) or Inventory → Barcodes".
- `app/build.gradle.kts`: **2.9.2 / 31**.

## Please (Cursor): build, test, deploy
1. `cd backend && npm install && npm test` (temp DB). All must pass, including `books.test.mjs` and `zz-golive-reset`.
   Never run `golive-reset.js` against production.
2. Production deploy: rsync backend, `npm run build && npm run migrate && pm2 restart bbt-api --update-env`;
   `curl https://api.krishnacontest.org/health` → migration 015, `"environment":"production"`.
   Quick check as admin: `GET /books/inactive` returns 200 (likely `[]`).
3. App: `./gradlew assembleProdRelease bundleProdRelease`. Fix trivial compile errors only (imports, a Compose API name) and list them.
   Copy to `/home/radha/Desktop/BBT-Launch/` as `BBT-2.9.2.apk` / `BBT-2.9.2.aab`. Install on the phone.
4. On the phone, as admin, using **test books only** (TST-…):
   - More → Books opens; chips work; "Switched off" loads.
   - Scan an unknown code in the search box → banner → tap TST-001 → linked; scan it again → opens TST-001's page.
   - Book page: edit title back and forth, schedule a price for tomorrow (shows under upcoming), remove and re-add a barcode, stock per place shows.
   - Switch TST-010 off → appears under Switched off → switch back on.
   - Add barcodes: queue shows TST books without barcode; link one, Skip one, a code already used shows the 409 message and stays.
   - Add a book `TST-050` (₹1, with a barcode) → appears with price and barcode. (It matches `^TST-[0-9]+$`, so the go-live reset removes it.)
   - Inventory tab (admin) no longer shows Barcodes; as `t_godown` it still does.
5. Commit on `main`: `Phase 24: one Books section (details, prices, barcodes, stock, fast barcode mode) (2.9.2)`. Do not push.
6. Report: test count, /health output, build result (and any compile fixes), artifact paths, phone check results, commit hash.
