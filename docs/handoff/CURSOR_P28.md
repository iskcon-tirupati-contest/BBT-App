# Cursor handoff: Phase 28 + 28b: buying from suppliers (Android 2.11.0)

The user does the testing. Cursor only commits, builds and deploys.

## What changed
Phase 28 (already committed as `cf30e8b`)
- `backend/migrations/018_purchasing.sql`: new role `bbt_admin`; tables suppliers, supplier_books,
  purchase_orders (+lines), purchase_bills (+lines, the goods received note), supplier_payments, bank_payouts.
- `backend/src/purchasing.ts` (PurchasingApi), `main.ts`, `core-api.ts`/`onboarding.ts` (role), `golive-reset.ts`, test.
- Android: `Purchasing.kt`, `PurchaseShell.kt`, `PurchasePdf.kt`, FileProvider. Version 2.11.0 (versionCode 33).

Phase 28b (uncommitted): fitted to the real supplier bills
- `backend/migrations/019_purchasing_bills.sql` (new) upgrades 018:
  - Suppliers: GST state and PAN, MSME, LUT, group, bank branch, payment terms, usual delivery days, extra columns.
  - Order and bill lines can be other items (pamphlets, bags) with unit, HSN and GST %.
  - Bills: tax invoice or bill of supply, IGST or CGST + SGST, freight, round off, transporter and LR, e-way bill, IRN,
    due date, checked-in date. Bills can also be recorded without an order.
- `backend/src/purchasing.ts`: new routes `POST /purchase-bills/direct` and `GET /purchase-bills/:id`.
  Delivery days are learned per supplier; there's an overdue count.
- `backend/test/purchasing.test.mjs`: new cases.
- `backend/scripts/import-suppliers.mjs` (new): loads the 9 suppliers from `data/suppliers-private.json` into the
  app through the API, once (step 6 below). That file holds **confidential bank details**: it is git-ignored and is
  used only for this one import, then deleted.
- Android: `Purchasing.kt`, `PurchasePdf.kt`:
  - the bill form now has GST, transport, freight and extra details
  - "Other item" lines
  - "Record a bill without an order" on the supplier's page
  - a fuller supplier form
  - a 3-copy PDF for every bill

## Please (commit, build, deploy)
1. Commit on `main`, these paths only (leave `CLAUDE.md`, `.kotlin/`, `backend/uploads/`, `docs/meeting/` alone):
   `backend/migrations/019_purchasing_bills.sql backend/src/purchasing.ts backend/test/purchasing.test.mjs
   backend/scripts/import-suppliers.mjs app/ docs/handoff/CURSOR_P28.md`
   Never add anything under `data/`. Before committing, run `git status`: `data/suppliers-private.json` must not be listed.
   Message: `Phase 28b: purchasing fitted to supplier bills (GST, transport, other items, bills without an order, delivery days)`
2. Server: take a DB backup (`pg_dump`, as in earlier phases), then pull/rsync the repo.
   Exclude `data/` from the rsync: the private file must never reach the server's disk.
3. `cd backend && npm ci && npm run build && npm run migrate && pm2 restart bbt-api`.
   Migrate must report `019_purchasing_bills` applied, and also `018_purchasing` if it wasn't deployed before.
4. Optional, only if the user has RazorpayX: add `RAZORPAYX_WEBHOOK_SECRET=<secret>` to the backend `.env`, then `pm2 restart bbt-api`.
   Without it, the regular `RAZORPAY_WEBHOOK_SECRET` is used. The user sets up the webhook in the RazorpayX dashboard
   (URL `https://api.krishnacontest.org/webhooks/razorpayx`, events `payout.processed`, `payout.reversed`, `payout.failed`).
   That needs the user's login, so ask them to do it.
5. Smoke check, read-only: `curl -s https://api.krishnacontest.org/purchasing/summary` should return 401 (the route exists).
6. **One-time supplier import** (on this laptop, after step 3 succeeded).
   - Ask the user to type the super-admin username and password into the terminal. Don't write them in any file or in chat.
   - Don't open or print the JSON file; the script reads it. Its output shows names, GSTINs and book matches, never account numbers.
   1. Dry run (saves nothing):
      `API_URL=https://api.krishnacontest.org ADMIN_USER=… ADMIN_PASS=… node backend/scripts/import-suppliers.mjs data/suppliers-private.json`
      It should list 9 suppliers marked `+`. Books not found in the catalogue are listed at the end; that's expected.
   2. Same command with `--apply` at the end. It must finish with `Done.`
   3. Check in the app (More → Purchases → Suppliers) that the 9 suppliers are there.
   4. Then delete the private file for good (no trash copy): `shred -u data/suppliers-private.json`.
      The paper bills and photos stay with the user as the original source.
   5. From then on the details live only in the production database.
      Don't export, copy, quote or reuse them for anything else: not for testing, examples or reports.
7. Android: `./gradlew assembleProdRelease` (2.11.0) and install it on the admin phone.
8. Report the results to the user: counts only (suppliers added, books matched, books unmatched), no bank details.
