# Phase 17 handoff: separate cart screen and sale discount (app 2.4.0 / 17)

The backend type-checks (`npx tsc --noEmit`). Tests and the Android build have **not** been run.

## Backend
- **Migration `009_sale_discount.sql`:** adds `sales.discount_paise`/`discount_reason` and `razorpay_orders.discount_paise`/`discount_reason`.
- **Discount request fields:** `POST /sales` and `POST /payments/razorpay/start` accept `discountPaise` and `discountReason` (the reason is required when `discountPaise` > 0).
- **Discount limits:** a percentage of the cart's list total, by role:
  - seller 10%, stall manager 25%, admin 50%
  - overridable with `DISCOUNT_MAX_PCT_SELLER`, `DISCOUNT_MAX_PCT_MANAGER` and `DISCOUNT_MAX_PCT_ADMIN`
  - over the limit returns 403
  - `GET /payments/config` returns `discountMaxPct` for the logged-in person.
- **What gets stored:**
  - sale lines keep the list price
  - payments are for the net amount (list − discount); mixed cash must be less than net
  - Razorpay QR = net − cash; settle passes the stored discount
- **Totals are net everywhere:**
  - `totalPaise` in the `POST /sales` response, `GET /sales`, `/sales/mine` (plus `discountPaise`)
  - sale detail (plus `grossPaise`, `discountPaise`, `discountReason`)
  - the receipt shows SUBTOTAL / DISCOUNT / reason / TOTAL
- **Returns on a discounted sale** are refunded in proportion to what was paid (`refund = returned list value × paid / list total`). The last return pays the exact remainder, so the refunds add up to what the customer paid.
- **Sales summary:** adds `discount_paise` and `discounted` (count) per day/stall and in the totals.
- **Tests:** new `test/discount.test.mjs` (limits, reason, net payments, mixed, receipt text, pro-rata returns, report).

## Android (2.4.0 / 17)
- **New `LiveCart.kt`:**
  - `CartReview`: a separate cart screen with a book card per line, a pill stepper (− qty +, capped at stock), a delete icon, "Add books" / "Scan more", and Clear (with a confirm)
  - `DiscountCard`: ₹ or %, quick % chips up to the role limit, reason chips or a typed reason, Apply/Remove
  - `BillSummary`: books total, discount, amount to pay, "Customer saves ₹…"
  - `ViewCartBar`: a green bar under the catalogue
  - `CheckoutPanel`: UPI/Cash/Mixed and Complete Sale
- **Sell tab (`LiveSellTab.kt`):**
  - The catalogue no longer has the big Current Sale sheet. It shows the "View cart" bar, which opens the cart screen.
  - Cash, stall QR and Razorpay bodies send the discount.
  - The old `SalePanel` was removed and `PayMode` moved to `LiveCart.kt`.
- **Scanner:** the button now says "Review cart • n books • ₹…", and closing the scanner with items opens the cart screen directly.
- **`LiveSession`:**
  - `discountPaise`, `discountReason`, `discountMaxPct`
  - `cartGrossPaise`, `cartDiscountPaise` (capped by limit and total)
  - `cartEstimatePaise` is now **net**, so the Cash, Mixed, QR and offline paths use the discounted amount
  - `clearCart()` replaces `cart.clear()` and also resets the discount
- **Reports:**
  - sale cards show "Discount ₹…"
  - sale detail shows "List ₹… − discount ₹… (reason)"
  - the admin Sales report shows discounts given

## Please (Cursor): build and deploy only (the user tests personally)
1. `cd backend && npm install && npm test` — deploy only if all pass; otherwise report the failure.
2. Deploy backend: `npm run build`, `npm run migrate` (009), `pm2 restart bbt-api`, `curl https://api.krishnacontest.org/health` (expect migration 009).
3. `./gradlew assembleRelease bundleRelease` (fix trivial compile errors only and list them); install the 2.4.0 APK on the phone; copy APK + AAB to `/home/radha/Desktop/BBT-Launch/`.
4. Commit on `main`: `Phase 17: separate cart screen, sale discount with role limits (2.4.0)`. Do not push.
5. Report: test count, health output, build result, artifact paths, commit hash. No phone testing.
