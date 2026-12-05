# Cursor handoff: Phase 4 (new sell screen: barcode scan + search, cash change, Razorpay UPI)

**Author:** Claude. Backend type-check passes. The new tests and the Kotlin are not run or compiled yet.
**App version:** 1.6.0 (versionCode 8). **New migration:** `007_barcodes_razorpay.sql` (additive; it rewrites one CHECK on `sale_payments` without changing any existing rows).

## What changed
### Backend
- `migrations/007_barcodes_razorpay.sql`:
  - `book_barcodes`, seeded from `books.isbn`.
  - `sale_payments.razorpay_payment_id`. A UPI payment now needs either a stall QR or a Razorpay payment id.
  - `razorpay_orders`.
- `src/checkout.ts` (new `CheckoutApi`):
  - `insertSale()` is now the single sale writer; `POST /sales` uses it, with unchanged behaviour.
  - `GET /barcodes/:code` accepts EAN-13 and ISBN-10 for the same book, and also matches `books.isbn`. `POST /barcodes` links a barcode (stall manager, godown keeper or admin).
  - `GET /payments/config` → `{razorpay: bool}`. This is true only when `RAZORPAY_KEY_ID` and `RAZORPAY_KEY_SECRET` are set.
  - `POST /payments/razorpay/start` asks Razorpay for a single-use UPI QR for the exact cart total. **No sale and no stock change happen yet.**
  - `GET /payments/razorpay/orders/:id` is polled by the app. The server checks with Razorpay; once there's a captured payment it writes the sale (sale id = order id).
  - `POST /payments/razorpay/cancel` checks for a late payment first, then closes the QR.
  - `POST /webhooks/razorpay`: the `qr_code.credited` event, with the HMAC signature checked against `RAZORPAY_WEBHOOK_SECRET`.
  - `GET /payments/razorpay/review` (admin): payments that arrived but couldn't become a sale (wrong amount, shift already closed, price changed).
- `src/main.ts`:
  - `rawBody: true` (needed for the webhook signature).
  - `/stock` and `/books` return `barcodes`.
  - Shift close is refused while a Razorpay QR is still live.
- `test/run-local.sh` starts the API with fake Razorpay settings. `test/checkout.test.mjs` (6 tests) serves a fake Razorpay on port 4299, so nothing touches the internet.

### Android
- `LiveSellTab.kt` is rewritten to match the agreed wireframe:
  - One field takes both a hardware barcode scanner (keyboard input + Enter) and typed search, plus a camera scan button (Google code scanner).
  - Cart with − and + buttons.
  - Cash screen with quick amounts and the change to give.
  - UPI screen: a Razorpay QR with automatic confirmation, countdown, "Switch to cash" and Cancel. If Razorpay isn't configured, it falls back to the stall QR.
  - Managers can link an unknown barcode from search results.
- New dependency: `com.google.android.gms:play-services-code-scanner:16.1.0`.
- `LiveScreen.kt` and `LiveSession.kt`: wiring and `razorpayEnabled`.

## 1. Backend tests
```bash
cd /home/radha/BBT-Application/backend && npm test
```
Expected: 34/34 pass (28 + 6). If anything fails, send Claude the failing assertion and the API log tail. Don't edit tests.

## 2. Android build
```bash
cd /home/radha/BBT-Application
./gradlew clean testDebugUnitTest assembleDebug assembleRelease
```
Fix only mechanical compile errors and list each fix. If the release build fails on R8 for the ML Kit code scanner, add the keep rule that R8 prints and report it.

## 3. Commit, push, deploy backend (migration 007)
```bash
git add -A app backend docs/handoff/CURSOR_P4.md
git commit -m "Phase 4: POS redesign with barcode scan/search, cash change, Razorpay dynamic UPI QR (server-confirmed)"
git push origin main
# server: back up first
pg_dump ... > ~/bbt_pre_007_$(date +%F).dump        # same method as the 006 backup
cd /home/ubuntu/apps/bbt-app && git pull --ff-only && cd backend && npm ci && npm run build && npm run migrate && pm2 restart bbt-api
curl -sS https://api.krishnacontest.org/health
psql ... -c "SELECT count(*) FROM book_barcodes"      # report the number (seeded from ISBNs)
```
**Don't set Razorpay keys on the server.** The user will provide them later. Without keys, `/payments/config` returns `razorpay:false` and the app uses the stall QR, so production behaviour is unchanged.

## 4. Install 1.6.0 and check manually (no production sales)
1. **seller_gt → Sell:**
   - The header shows the stall, today's total and the shift status.
   - Typing a title shows search results with language, stock and price. Tap Add and the item appears in the cart.
   - Scan a real book's barcode with the camera button: either it's added or "Unknown barcode" shows.
   - If a USB/Bluetooth scanner is available, test it too (it should add the book on Enter).
   - Tap **Cash**, enter 2000, and check that "Give change" is correct. **Tap Back; don't confirm.**
   - Tap **UPI**: with no keys it shows the stall QR screen. Tap Back.
   - Clear the cart.
2. As a stall_manager (if a test login exists): after an unknown barcode, the search results show **Link**. Don't link on production unless the code is correct.
3. Logout and login still work.

## 5. Later (when the user provides Razorpay test keys)
- On the server, add `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET` and `RAZORPAY_WEBHOOK_SECRET` to the bbt-api PM2 environment, then run `pm2 restart bbt-api --update-env`.
- In the Razorpay Dashboard, add the webhook `https://api.krishnacontest.org/webhooks/razorpay` with the event `qr_code.credited`, using the same secret.
- Run a ₹1 test sale on a non-production test stall.

## Report back to Claude
The test summary, build result and fixes, the migration, health and book_barcodes count, and the results of checks 1–3 with screenshots (sell screen, search, cash change, UPI fallback).
