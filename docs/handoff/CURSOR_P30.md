# Cursor handoff: Phase 30: seller fixes before the mock (Android 2.12.0, versionCode 35)

Running list for 26 Dec 2026. The user sends this once, when the list is complete. Mock: 27 Dec 2026.

## What changed
1. **No shift, no selling.** Sell, Scan and the Home shortcuts are off (greyed bar buttons, reason shown) until the
   seller has an open shift of their own.
2. **Minimum and maximum price, Available offers, donation.**
   - The existing price is the minimum. `books.max_price_paise` is the optional maximum.
   - Checkout shows Min / Max pills per title. Max adds (max - min) x quantity to "Available offers".
   - Offers are free items: Poster (Rs 5) and Back to Godhead (Rs 50) first, plus anything scanned or picked from the
     stall's stock that fits. They reduce stall stock. What is not used is recorded as a donation.
   - A discount is taken from the extra first, so donation = max(0, extra - offers - discount).
   - Voids put the free items back. Returns refund the minimum price.
   - Admin sets the maximum and "Show in Available offers" on the book page (app and web admin).
   - Sales report shows donations and free items.
3. **Checkout.** Full screen (no bottom bar), optional name and mobile, summary with every item, offers, discount,
   donation and grand total. Success screens have Share receipt, and WhatsApp to the customer when a mobile was entered.
4. **Stall stock and next-day restock.**
   - Seller Stock tab: Current (title, language, price, quantity, language pills), Received and Sent, by date with filters.
   - When a stall shift closes, the server lists what it sold (free items included, voids and returns taken off) as a
     pending restock. A second shift the same day adds to the same list.
   - Admin: Allocate -> Restock. Edit quantities, remove or add books, Pack and send (a normal challan).
     Red count on Allocate, a card on Home, and a message within a minute while the app is open. No phone push.
   - Seller: ticks every book in the pack, then approves, or raises a ticket for missing or damaged books.
     Good books join the stock; the admin solves the ticket (in the godown, at the stall, or lost).
5. **Parked:** sending messages automatically from the BBT WhatsApp number. Nothing built yet.

Files: `backend/migrations/020_price_range_offers.sql`, `021_restock_tickets.sql` (new), `backend/test/offers.test.mjs`,
`restock.test.mjs` (new), `backend/src/` (restock.ts new, inventory, attendance, main, checkout, selling, shared, aftersales, sales, books, core-api, shop, golive-reset, policies), `web/admin/admin.js`,
`app/` (AdminRestock.kt new, LiveStockTab rewritten, AdminShiftsTab, AdminShell, AdminHomeTab, LiveHomeTab, Sell, Cart, Session, Screen, Scan, Receipts, Offline, Books, Reports, RoyalUi, version).

Checked by Claude: backend `tsc` and JS syntax only. **Not run:** backend tests, migration, Android compile.

## Please, in this order
1. Run the backend tests on the temporary test database (`backend/test/run-local.sh`), including `offers.test.mjs` and `restock.test.mjs`.
   Compile Android: `./gradlew assembleProdRelease`. If anything fails, stop and report the output; do not deploy.
2. Commit on `main`: `backend/src backend/migrations backend/test web/admin app docs/handoff/CURSOR_P30.md`. Leave `CLAUDE.md`, `.kotlin/`, `backend/uploads/`, `docs/meeting/`, `docs/blessing/` alone.
   Message: `Phase 30: min/max price with free offers and donation, full-screen checkout, receipt sharing, stall restock and tickets, no selling without a shift`
3. Production DB backup, then deploy the backend and web admin: `npm ci && npm run build && npm run migrate && pm2 restart bbt-api`.
   Migrate must report `020_price_range_offers` and `021_restock_tickets`. Check `/health`.
   **Server first, app second:** the new app needs the new server. The old app (2.11.0) keeps working with the new server.
   If `POLICY_UPDATED` is set in the server `.env`, change it to `2026-12-26` (the privacy text changed).
4. Build the signed Play bundle: `./gradlew bundleProdRelease` (2.12.0, 35). Give the user the `.aab` path for
   Play Console -> Internal testing. Install the release build on the test phone if its signature allows it.
5. Report: test result, migration, health, `.aab` path.

## The user does this before the mock
- Set the maximum price on the books that have one (Books -> book -> Maximum price).
- Receive Poster and Back to Godhead stock in the godown and send it to each mock stall. Without stock they show as
  "no stock at this stall". If BTG is already in the catalogue under another name, switch on "Show in Available offers"
  there and stop selling the new `OFFER-BTG` entry.
- Play Console -> Data safety: customer name and phone number are now collected (optional, for the receipt).

## Test on the phone
- Seller without a shift: Sell and Scan are grey and say why.
- Book 350/400, quantity 2, Max: offers show Rs 100. Add BTG and a poster: Rs 45 left, shown as donation, total Rs 800.
- Back to Min: offers are removed, total Rs 700.
- Scan an item for offers, then close and scan normally: the second scan goes to the cart.
- Cash, UPI and mixed sales; receipt shared; WhatsApp opens the customer's chat.
- Void the sale: book, BTG and poster are back in stock.
- Stock tab: language pills change the list and totals; Received and Sent filter by date.
- Close the stall shift: within a minute the admin sees the stall under Allocate -> Restock with the books sold.
  Change a quantity, remove one book, add one, then Pack and send. Godown stock drops.
- Seller: the pack shows on Home and Stock. Mark one book missing and one damaged, raise the ticket: only good books are added.
- Admin: solve the ticket as "In the godown": the missing book is back in godown stock, and the seller sees the answer.
- Send a second pack and approve it with no issues.
