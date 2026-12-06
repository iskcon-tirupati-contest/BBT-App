# Phases 10–14 handoff: mixed payment, receipts, part returns, offline selling, backend split, go-live (app 2.1.0 / 14)

The backend type-checks cleanly (`npx tsc --noEmit`). The backend tests and the Android build have **not** been run yet; please run both.

## Backend
- **Migration `008_mixed_returns_receipts.sql`:**
  - `sales.payment_method` now also allows `mixed`
  - `sales.receipt_no` (sequence, existing sales backfilled in time order)
  - `sales.client_created_at`
  - `razorpay_orders.cash_paise`
  - new tables `sale_returns` and `sale_return_lines`
  - movement kind `sale_return`
  - new indexes, and grants to `bbt_app_user`
- **Mixed payment:**
  - `POST /sales` accepts `paymentMethod: "mixed"` with `cashPaise` and `qrCodeId`; this writes a cash row and a UPI row to `sale_payments`.
  - `POST /payments/razorpay/start` accepts `cashPaise`. The QR is for the UPI part only, and the cash part is recorded when the QR is paid.
- **Receipts:**
  - `GET /sales/:id/receipt` returns the sale detail plus `receiptLabel` (BBT-000123) and the share `text`.
  - `GET /sales/by-receipt/:no` looks a sale up by receipt number.
  - `POST /sales` now returns `receiptNo`.
- **Part returns:**
  - `POST /returns {requestId, saleId, shiftId, lines, refundMethod, reason}`: stall manager or admin, within 30 days, open shift at the sale's stall.
  - The refund comes out of that shift: shift close expected cash/UPI and incentive credit are net of refunds (`SHIFT_MONEY_SQL`), and a refund can't exceed what the shift took by that method.
  - A void is blocked once a return exists.
  - `GET /returns?from&to&locationId` lists returns.
  - The sales summary report adds `refund_paise`, `books_returned` and `net_paise`.
- **Offline support:** `POST /sales` accepts `clientCreatedAt` (within 3 days, up to 1 h of clock drift).
- **Clean-up:**
  - `main.ts` is now only bootstrap. Routes moved unchanged to `core-api.ts`, `selling.ts` and `imports.ts`; helpers are in `shared.ts`; new `aftersales.ts`.
  - Paging (`limit`/`offset`) on `GET /sales` and `GET /sales/mine`.
- **Go-live:**
  - `/health` returns the migration and the Razorpay mode.
  - On `NODE_ENV=production`, test Razorpay keys are switched off unless `RAZORPAY_ALLOW_TEST=true`. The startup log says which mode is active.
  - `backend/scripts/backup.sh`, `restore-check.sh`, `healthcheck.sh`
- **Tests:** new `test/aftersales.test.mjs`; `checkout.test.mjs` adds a mixed Razorpay test and an updated close total.

## Android (2.1.0 / 14)
- **Sell:** UPI | Cash | **Mixed**. Mixed takes the cash part, then a Razorpay QR (or the stall QR when Razorpay is off or the phone is offline) for the rest. The success dialog has a **Receipt** button, which shows the receipt with Share.
- **Performance → My sales:** shows the receipt number, "Cash + UPI", and a returned chip, with a Receipt button. Void is blocked once something has been returned.
- **Stall manager:** new **Receipts & returns** section. Find a sale by receipt number, pick the books coming back, choose refund cash or UPI, enter a reason, and tap Refund.
- **Offline (`LiveOffline.kt`):**
  - A `/sales` call that fails for lack of network is saved to the phone's outbox with `clientCreatedAt`; the stock on screen goes down and selling continues.
  - Sync runs every 15 s or on "Sync now".
  - If the server answers "Request ID reused", the sale already reached it and counts as synced.
  - Refused sales show in red with Remove.
  - On start-up without network, a seller uses the last saved data instead of being logged out.
- **Admin reports:** sales summary shows returns and the net total.

## Please (Cursor)
1. **Backend:**
   - Run `cd backend && npm install && npm test` (temp DB). All tests must pass: the old 39 plus the new ones. Fix small test or route issues and list them.
   - Deploy:
     - `npm run build`
     - `npm run migrate` against production (008)
     - set `NODE_ENV=production` and keep the current env
     - `pm2 restart`
     - `curl /health`
   - Razorpay is on test keys today. If the user wants test UPI to keep working on production until live keys arrive, set `RAZORPAY_ALLOW_TEST=true`; otherwise UPI falls back to the stall QR. Ask the user which.
   - Install the backup and health crons and run `restore-check.sh` once (see `docs/GO_LIVE_CHECKLIST.md` §1).
2. **Android:** run `./gradlew assembleRelease` (fix trivial compile issues, e.g. the deprecated `Icons.Filled.CallSplit` → `Icons.AutoMirrored.Filled.CallSplit`) and install 2.1.0.
3. **Phone checks:**
   - **Mixed with stall QR:** cash ₹50 + UPI rest. The sale card shows "Cash + UPI" and the detail shows both parts.
   - **Mixed with Razorpay** (if enabled): the QR shows only the UPI part; pay it and the sale appears.
   - **Receipt** from the success dialog and from My sales: the text shows the lines, total and payment, and Share opens the share sheet.
   - **Stall manager → Receipts & returns:** find by number, return 1 book (cash), and check stock goes up by 1 and "Returned ₹…" shows. Over-returning is refused. Voiding that sale is now refused.
   - **Offline:** turn on aeroplane mode, make a cash sale. It shows "Saved on this phone", the yellow banner shows 1 waiting, and stock drops. Turn the network back on: it syncs within 15 s, the banner clears, and the sale is in My sales with the right time. Kill the app while offline and reopen: it opens with the saved data instead of the login screen.
   - **Shift close after a return:** expected cash = sales cash − cash refunds, and the differences are 0 when counted exactly.
4. Commit on `main`: `Phases 10-14: mixed payment, receipts, part returns, offline selling, backend split, go-live hardening (2.1.0)`. Push only if the user asks.
5. Report: test counts, deploy result, `/health` output, the backup file path and restore-check output, and phone check results with screenshots.
