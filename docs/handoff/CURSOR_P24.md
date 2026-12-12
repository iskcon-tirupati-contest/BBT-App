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
- `AdminShell.kt` (More):
  - Chip order **Books, Staff, Payroll, Stalls, Profile**. Tapping More opens Books.
  - In More sections the navy title bar is gone. The chips are pinned at the very top and only the section content scrolls.
  - Other tabs keep their title bar.
- `AdminBooksTab.kt` rewritten. Admin → More → **Books**:
  - **List:**
    - Slim catalogue card: total titles, a gold **+ New book** button at top right, one line of mini figures (godown, stalls, languages), and an unpriced warning if any.
    - Sticky 42dp search bar across the whole row, with an × to clear. It has no scan or add button.
      While the search is focused or has text, the bottom navigation bar hides (`session.adminFullScreen`). Back clears the search first.
    - Rows of books with **no barcode** have a gold scan button on the right. Its camera scan links the code straight to that book (`POST /barcodes`).
      Books that already have a barcode or ISBN show no button.
    - Filter chips: wide royal **Language** picker (menu with a book count per language and a tick on the chosen one), **In stock**, **Out of stock**, **Not selling** (was "switched off": `active=false`, loads `/books/inactive`).
    - Segmented **All / In godown / In stalls**. This sets which stock counts: on its own, "In godown" lists books with godown stock; with "Out of stock" it lists books with none in the godown.
    - Rows show name, language, price and a green tick (in stock) or red cross (out of stock).
  - **Book page** (royal editor; Back closes):
    - Navy hero with a large generated cover, name, language, price and On sale / Not selling.
    - Stock tiles: Total, In godown, In stalls (stalls only if >0), plus a per-place list when there is more than one place.
    - Details: name, language dropdown (plus "New language…"), price. A changed price shows "applies from" (today or later). No SKU.
    - A Save bar (Undo / Save changes) appears only when something changed. Save calls `/books/update`, then `/books/price` if the price changed.
    - **On sale** switch. Turning it off asks for confirmation.
    - Barcodes: list, remove, scan to add.
    - Stock is read-only here (it changes through Inventory).
  - **Add a book:** name, language dropdown, price, optional barcode (camera). No SKU field: the app generates `BBT-<20 hex>`.
  - The fast barcode mode and the Paste list button were removed from Books. Admin bulk barcode import stays in **Inventory → Barcodes** (unchanged for admin and godown keeper).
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
   - More opens on Books. Chips stay pinned at the top on Books, Staff, Payroll, Stalls and Profile. No navy title bar in these sections.
   - Language dropdown, In stock / Out of stock, Not selling and All / In godown / In stalls all filter as described. Rows show the tick or cross.
   - Tap the search bar: the bottom bar hides. Type, then tap × to clear. Back clears the search and the bar returns.
   - Search "TST-00": rows without a barcode show the scan button. Scan any test barcode on TST-001 → message "linked" and its button disappears.
     Scanning the same code on TST-002 shows "already linked" and links nothing.
   - The New book button sits on the catalogue card. The language picker lists counts, and a tick shows on the chosen language.
   - On TST-001's page:
     - Change the name and save, then change it back.
     - Change the language through the dropdown.
     - Set a price for tomorrow: the "Coming" line shows. Then set it back to ₹1 from today.
     - Remove the barcode and add it again.
   - Turn TST-010 off (confirm) → it is listed under Not selling → turn it back on.
   - **Do not** use + Add on production: new books get a `BBT-…` code that the go-live reset does not remove.
     If you must test it, name the book "Test add book", and turn it off afterwards.
5. Commit on `main`: `Phase 24: one Books section, pinned More tabs, royal book editor (2.9.2)`. Do not push.
6. Report: test count, /health output, build result (and any compile fixes), artifact paths, phone check results, commit hash.
