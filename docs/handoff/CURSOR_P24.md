# Phase 24 handoff: one Books section for admin, royal More (app 2.9.2 / 31)

Builds on Phase 0 (`CURSOR_P23.md`, 2.9.1 / 30). If P23 has not been deployed and committed yet, do both together (same steps).

## What changed
**Backend** (tsc not re-run after the cover change; tests not run)
- `backend/src/books.ts` (`BooksApi`, registered in `main.ts`):
  - `GET /books/:id/detail` (admin/auditor): book (now with `cover_id`), STANDARD price history (`upcoming`), barcodes (ISBN as `removable:false`), stock per place.
  - `GET /books/inactive` (admin): titles not selling (`active=false`), now with `cover_id`.
  - `POST /books/create` (admin, `requestId`): title + optional price (from today) + optional barcode, all or nothing; 409 on duplicate SKU / barcode in use.
  - **New** `POST /books/cover` (admin, `requestId`): `{bookId, photo: base64 JPEG}` sets/replaces the cover, `photo: null` removes it → `{coverId}`.
    Files go to `COVER_DIR` (default `uploads/covers`, same pattern as attendance photos, max 1.5 MB, JPEG only).
  - **New** `GET /books/cover/:id` (any signed-in user): the JPEG.
- `core-api.ts`: `GET /books` also returns `cover_id`.
- **New migration** `backend/migrations/016_book_covers.sql`: `books.cover_id uuid`.
- Test: `backend/test/books.test.mjs` (incl. a cover test).

**App** (written, not compiled)
- `AdminShell.kt` (More):
  - Tabs in the order **Books, Staff, Payroll, Stalls, Profile**; More opens on Books.
  - No navy title bar in More sections.
  - New pinned **MoreTabsBar**: serif labels; the chosen tab is a navy pill with a gold rim and a lotus dot, and the bar scrolls itself to keep it in view.
  - Moving between More sections uses its own transition: the new section slides in from its side with a slight zoom, plus a small 3D page turn (`rotationY`). Other tabs keep `slideByOrder`.
  - Uses `AnimatedVisibilityScope.transition` (`@OptIn(ExperimentalAnimationApi)`).
- `BookCovers.kt` (new):
  - Downloads covers once and keeps them in memory (`rememberCover`).
  - `rememberCoverPicker` launches the camera (`TakePicturePreview`, asks for CAMERA permission if needed) or the gallery (`PickVisualMedia`).
  - Pictures are compressed to JPEG (`coverToBase64`).
  - Other pieces: a royal `CoverPickerDialog`, `BookCover` (photo or generated cover), `BookThumb`, `languageShort`.
- `AdminBooksTab.kt` rewritten:
  - **List:**
    - Slim catalogue card: animated count, gold **+ New book** at top right, figures as `187,698 G · 9,305 S · 13 L`, slow shine. The unpriced line is removed.
    - Sticky 44dp search bar across the whole row. Inside it: an × to clear, and a **language badge** (`ALL` / `EN` / `TE`…) that opens a royal language menu with counts.
      While searching, the bottom bar hides; Back clears the search.
    - One status group: **In stock / Out of stock / Not selling**. Only one can be on; tapping it again clears it.
    - **All / In godown / In stalls** across the full width, with a sliding navy pill. This sets which stock the status counts.
    - Rows show the cover thumbnail, name, language and price. The only marks are for what needs attention:
      - a red ✕ when out of stock;
      - "No price" in red;
      - a gold scan button when the book has no barcode, which links the scan straight to that book.
    - Rows fade in one after another.
  - **Book page:**
    - Soft zoom in and out from the list.
    - The cover swings in (3D). **Tap the cover** to take, choose or remove a photo.
    - The **On sale** switch is inside the hero card.
    - Stock tiles count up.
    - Details: name, language dropdown, price, and "applies from" when the price changes.
    - Barcodes card.
    - A Save bar slides up only when something changed.
    - The "Stock changes go through…" text is removed. A shimmer placeholder shows while the page loads.
  - **Add a book:**
    - A premium dialog that pops in.
    - Navy header with a live cover preview; tap it to add a photo.
    - Fields: name, language dropdown, price, and barcode with a scan button. A gold "Add book" button.
    - The SKU is generated (`BBT-<20 hex>`). After creating, the cover is uploaded and the new book's page opens.
- **More kit** (`MoreKit.kt`, new): shared royal pieces used by every More section.
  - Slim navy hero with shine, counting figures and a gold action pill (`MoreHero`, `GoldPill`).
  - Search pill with × (`RoyalSearchPill`), sliding segmented switch (`RoyalSegmented`), serif panels with a gold rule (`RoyalPanel`), gold-tick chips (`RoyalToggle`).
  - Back row, rising save bar, gold-ringed avatar, and a premium dialog that springs in (`RoyalDialog`).
- **Staff** (`AdminStaffProfile.kt`, `AdminStaffTab.kt`):
  - The list has a slim "Our sevaks" hero (Add staff at top right), a pinned search + filter bar (the bottom bar hides while searching), and cards with a role-coloured ribbon.
  - Profile: a floating navy card with a gold-ringed avatar and a sliding 7/30/90-day switch; panels restyled.
  - Active/Inactive is now a switch; turning it off asks for confirmation.
  - Editor: grouped panels (Login & role, Personal, Education, Previous work, References, Documents) with gold-tick chips and a bottom save bar. Same API calls and fields as before.
- **Payroll** (`Payroll.kt`):
  - Month pill with gold arrows; the month slides as it changes.
  - Shining totals hero, royal panels and gold "Generate payslips" pill.
  - Gold border on rows that crossed the threshold.
  - Rules and per-person pay dialogs are royal dialogs: Default / Own chips replace the checkboxes; there is a Paid / Not paid card.
  - Same API calls.
- **Stalls** (`AdminStallsTab.kt`):
  - "Our places" hero with Add place.
  - Place cards: gold-bordered badge, live dot, and an on/off switch (turning off asks first).
  - Radius is a sliding switch; the Pin button shines.
  - Add and Rename are royal dialogs.
- **Profile** (`AdminHomeTab.kt` → `AdminProfileTab`):
  - Centred identity card with figures (stalls, staff, UPI QRs).
  - Account panel; Refresh and Log out rows (Log out asks first); the app version at the bottom.
- `InventoryWorkspace.kt`: unchanged in the end (admin keeps Inventory → Barcodes for bulk paste).
- `LiveSellTab.kt`: unknown-barcode message says "link it in Books (admin) or Inventory → Barcodes".
- `app/build.gradle.kts`: **2.9.2 / 31**.

## Please (Cursor): build, test, deploy
1. `cd backend && npm install && npx tsc --noEmit && npm test` (temp DB). All must pass, incl. `books.test.mjs` and `zz-golive-reset`.
   Never run `golive-reset.js` against production.
2. Production deploy: rsync backend, `npm run build && npm run migrate && pm2 restart bbt-api --update-env`;
   `curl https://api.krishnacontest.org/health` → migration **016**, `"environment":"production"`.
   Make sure `uploads/covers` is writable by the API user and is excluded from rsync `--delete` (like `uploads/attendance`).
3. App: `./gradlew assembleProdRelease bundleProdRelease`. Fix trivial compile errors only (imports, a Compose API name/opt-in) and list them.
   Copy to `/home/radha/Desktop/BBT-Launch/` as `BBT-2.9.2.apk` / `BBT-2.9.2.aab`. Install on the phone.
4. On the phone, as admin, using **test books only** (TST-…):
   - More:
     - More opens on Books.
     - Tabs stay pinned and the chosen tab is the navy/gold pill.
     - Switching tabs slides and turns smoothly; no flicker or clipping on Staff, Payroll, Stalls, Profile.
   - Books list:
     - The card reads `… G · … S · … L`.
     - Language badge in the search bar: pick Telugu → the badge shows `TE` and the list filters.
     - In stock / Out of stock / Not selling: only one is on at a time.
     - Out-of-stock rows show the red ✕. Rows with price, barcode and stock show no marks.
     - Search hides the bottom bar; × clears the search.
   - Scan button: scan a test barcode on a TST row without one → linked, and the button disappears.
   - TST-001's page:
     - Tap the cover → choose from gallery → the cover shows in the list too. Take a photo → it replaces the cover. Remove → generated cover.
     - Turn On sale off (confirm) → the book is under Not selling → turn it back on.
     - Change name, language and price → the Save bar appears → save. Put the original values back.
   - Staff:
     - Search for a name → the bottom bar hides; Back clears the search.
     - Open a test seller → switch 7/30/90 days. Open Edit → change nothing → Cancel.
     - Do not deactivate real staff.
   - Payroll:
     - Step back and forward a month (the month slides; you can't go past this month).
     - Open Rules → Cancel. Open a person → the Default / Own chips show → Close.
   - Stalls: change a test stall's radius pill (don't re-pin real stalls); open Rename → Cancel; Add place → Cancel.
   - Profile: Log out asks first → Cancel.
   - **Do not** use + New book on production (new books get a `BBT-…` code the go-live reset does not remove).
     If you must, name it "Test add book" and turn it off afterwards.
5. Commit on `main`: `Phase 24: one Books section, book covers, royal More sections and transitions (2.9.2)`. Do not push.
6. Report: test count, /health output, build result (and any compile fixes), artifact paths, phone check results, commit hash.
