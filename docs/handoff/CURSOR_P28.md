# Cursor handoff: Phase 28: buying books from suppliers (Android 2.11.0)

The user does the testing. Cursor only commits, builds and deploys.

## What changed (uncommitted on main)
Backend
- `backend/migrations/018_purchasing.sql`: new role `bbt_admin`; tables suppliers, supplier_books,
  purchase_orders (+lines), purchase_bills (+lines, the goods received note), supplier_payments, bank_payouts.
- `backend/src/purchasing.ts` (PurchasingApi), registered in `main.ts`.
  Routes: `/purchasing/summary`, `/suppliers*`, `/purchase-orders*`, `/supplier-payments*`, `/bank-payouts*`,
  `POST /webhooks/razorpayx` (RazorpayX payout events).
- `core-api.ts`, `onboarding.ts`: staff may be given the role `bbt_admin`.
- `golive-reset.ts`: go-live reset also clears purchase orders, bills, payments and payouts (suppliers stay).
- `backend/test/purchasing.test.mjs` (new).

Android
- New: `Purchasing.kt`, `PurchaseShell.kt`, `PurchasePdf.kt`, `res/xml/file_paths.xml`; FileProvider in `AndroidManifest.xml`.
- Super admin: More → Purchases, a home alert and tile for orders waiting for approval.
- A `bbt_admin` login opens its own purchasing home.
- Staff screen can create "BBT admin (buying)".
- Version 2.11.0 (versionCode 33).

## Please (commit, build, deploy)
1. Commit on `main`, these paths only (leave `CLAUDE.md`, `.kotlin/`, `backend/uploads/`, `docs/meeting/` alone):
   `backend/migrations/018_purchasing.sql backend/src/purchasing.ts backend/src/main.ts backend/src/core-api.ts
   backend/src/onboarding.ts backend/src/golive-reset.ts backend/test/purchasing.test.mjs app/ docs/handoff/CURSOR_P28.md`
   Message: `Phase 28: suppliers, purchase orders with super-admin approval, goods received with bill, supplier payments, RazorpayX payouts`
2. Server: take a DB backup (`pg_dump`, as in earlier phases), then pull/rsync the repo.
3. `cd backend && npm ci && npm run build && npm run migrate && pm2 restart bbt-api`.
   The migrate step must report that `018_purchasing` was applied.
4. Optional, only if the user has RazorpayX: add `RAZORPAYX_WEBHOOK_SECRET=<secret>` to the backend `.env`, then `pm2 restart bbt-api`.
   Without it, the regular `RAZORPAY_WEBHOOK_SECRET` is used. The user sets up the webhook in the RazorpayX dashboard
   (URL `https://api.krishnacontest.org/webhooks/razorpayx`, events `payout.processed`, `payout.reversed`, `payout.failed`).
   That needs the user's login, so ask them to do it.
5. Smoke check, read-only: `curl -s https://api.krishnacontest.org/purchasing/summary` should return 401 (the route exists).
6. Android: `./gradlew assembleProdRelease` (2.11.0) and install it on the admin phone.
7. Report the results to the user.
