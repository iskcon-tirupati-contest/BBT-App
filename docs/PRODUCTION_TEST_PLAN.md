# BBT Tirupati: production readiness and human testing plan

Goal: real testers use the app the way the stalls will, while bugs are fixed every day, until it is safe to run real money and stock on it.

## Who does what

| Who | Job |
|---|---|
| Testers (4–6 people) | Run the test scripts below on their own phones and log every problem in the bug sheet |
| You (owner) | Decide severity each evening and choose what gets fixed next |
| Claude Code | Fixes bugs in code, adds a test for every money/stock bug, writes the Cursor handoff |
| Cursor | Builds the APK, deploys the server, uploads to the Play testing track |

**Decision (2026-12-09): testing happens in the live app on the live server**, because no data is real yet.
Testers use separate **test places, ₹1 test books and test accounts**; live Razorpay is tested with ₹1 payments.
On launch day, a one-time **go-live reset** clears all test history and test data (see "Launch day" below).
The staging server / "BBT Test" build stays in the repo (`deploy/staging/`, `staging` flavor), unused, for after launch.

## Phase 0: preparation (1–2 days)

1. **Feature freeze** at 2.9.x. Only bug fixes from now on, no new features until launch.
2. **Live server, live app**: testers install the normal app.
3. **Test data in the live app** (`backend/scripts/seed-test-data.mjs`): Test Godown, Test Stall A/B/C, ten **₹1** books (TST-001…010),
   one ₹3,000 book (TST-099) for a **single** EMI test that is refunded afterwards, stock at the test places, and accounts
   t_auditor, t_godown, t_manager_a/b, t_seller1…4 linked only to test places. Real books/stalls/stock are not touched.
4. **Razorpay live keys** on the server (owner sets them). Test payments are ₹1–₹2; refund any you like from the Razorpay dashboard (fees are not returned).
5. **Distribution**: Play Console *internal testing* track for the live app (testers get updates automatically), or the APK link.
6. **Crash reporting**: built in (self-hosted): Admin → Reports → **App errors**.
7. **Bug sheet** (Google Sheet), one row per bug:
   `ID | Date | Tester | Phone + Android version | App version | Screen | Steps | Expected | Actual | Screenshot/video | Severity | Status | Fixed in`

## Severity and fix times

| Level | Meaning | Examples | Fix |
|---|---|---|---|
| S1 Blocker | Money, stock or attendance wrong; crash; data lost; can't sell | Cash total wrong, stock goes negative, Open Shift fails at the stall | Same day, hot build |
| S2 Major | Feature broken but there is a workaround | Report shows wrong date range, payslip not generated | Next build (within 1 day) |
| S3 Minor | Works but confusing or slow | Message unclear, slow screen | Batched every 2–3 days |
| S4 Cosmetic | Looks wrong | Text cut off, alignment | Before launch if time allows |

## Daily rhythm (test and fix at the same time)

| Time | What happens |
|---|---|
| Morning | Cursor publishes the day's build (e.g. 2.9.3) to staging + internal track; release notes list the fixed bug IDs |
| Day | Testers run that day's scripts, retest fixed bugs, and log new ones |
| 6 PM | You triage: set severity, pick the fix list (all S1 + S2 first) |
| Evening | Claude fixes the list (each money/stock fix gets an automated test) and hands off to Cursor |
| Night | Cursor runs `npm test`, builds and deploys to staging |

A bug is closed only when **the tester who found it** confirms it is fixed on the new build.

## Phase 1: scripted testing on staging (week 1)

Each tester owns a role, and roles rotate on day 4 so everyone sees every screen.

| Day | Area | Key checks |
|---|---|---|
| 1 | Login and setup | Every role logs in; wrong password; session expiry; admin creates staff, stalls, books, prices; pin stalls by GPS |
| 2 | Allocation and attendance | Allocate morning/evening shifts; Open Shift before the start (refused), during it (photo + GPS), far from the stall (refused), with a fake GPS app (refused); unpinned stall; late open; Close after the end; forget to close → 23:59 auto-close counts absent; photos visible to admin |
| 3 | Selling | Cash, stall UPI QR, mixed, EMI link, discount limits, scan barcode, sell without opening own shift (refused), void a sale, return/refund, receipt share, last person closes and counts cash |
| 4 | Offline and poor network | Airplane mode sale → sync later; switch network mid-payment; 2G speed; app killed mid-sale (pending banner recovers) |
| 5 | Inventory | Receive at godown, dispatch challan, stall receives all/part, stock count with differences, ledger matches stock, low-stock report |
| 6 | Payroll and reports | Shift credit = sales ÷ 2 per present member; threshold progress; edit salary/%; generate payslips for last month; mark paid; all 5 reports with date pickers |
| 7 | Whole-day simulation | Full shift day on 3 stalls: open, sell about 30 bills each, return, close, then the admin checks cash, stock and attendance all reconcile to the paisa |

**Device matrix** (at least one of each): Android 8–9 low-end (2 GB RAM), Android 11–12 mid-range, Android 13–14, small screen (5″), large font setting, battery saver on, location/camera permission denied then allowed.

**Reconciliation check every day** (admin): sum of sales = cash counted + UPI received; stock before − sold + received = stock after; attendance list matches who was really there.

## Phase 2: field pilot on production (week 2)

1. Cursor deploys the stable build to production; take a database backup first.
2. **One real stall, real sellers, real money**, for 5–7 days. Keep the old paper/register in parallel for the first 3 days and compare totals every evening.
3. Before the pilot starts, run the **go-live reset** (see below) so the pilot starts from clean data.
4. A daily 10-minute call with the pilot sellers: what was slow, confusing or wrong.
5. Hot fixes go to staging first, then production the same night (backup first).

## Phase 3: rollout

Add stalls 2–3 at a time every few days, watching crashes, cash differences and attendance each evening.

## Exit criteria: OK to go fully live

- No open S1 or S2 bugs; S3 bugs reviewed and accepted.
- 7 consecutive pilot days where cash, UPI, stock and attendance reconcile exactly.
- Crash-free sessions ≥ 99.5% (Crashlytics).
- Every Phase 1 script passed on at least 3 different phones.
- Backend test suite green; database restore drill done (restore last night's backup to staging and open the app on it).

## Launch day: go-live reset (once, before real selling)

1. All testers stop; every test shift is closed.
2. Backup: `backend/scripts/backup.sh` (and keep a copy off the server).
3. Dry run: `node dist/golive-reset.js`. It prints what will be cleared, test places/books/accounts found, and the opening stock kept.
4. Real run: `PHOTO_DIR=... node dist/golive-reset.js --confirm=GO-LIVE` (needs the database role that runs migrations).
5. Check stock of real places in the app (or do a physical count with Inventory → Counts). Current stock becomes the opening balance.
6. Allocate the first real shifts.

What it clears: sales, payments, returns, Razorpay orders, shifts, attendance and photos, cash closings, incentive credits, payslips,
stock movements, challans, receipts, adjustments, counts and app error reports. What it keeps: staff (with profiles and pay), real places,
books, prices, barcodes, UPI QR codes, payroll and incentive settings, current stock.

## Production checklist (before Phase 2)

- [ ] Razorpay live keys + live webhook secret set on the server (never in the repo); test payment + refund done
- [ ] Policy pages: real support email and phone (POLICY_* env), privacy policy URL works
- [ ] Nightly `pg_dump` backup kept 14 days + an off-server copy; restore tested
- [ ] Photo folder (`PHOTO_DIR`) backed up and outside the deploy folder
- [ ] pm2 auto-restart on reboot, log rotation, disk-space alert
- [ ] Uptime monitor on `/health` with an SMS/email alert
- [ ] nginx: HTTPS, `client_max_body_size 4m`, login rate limit active
- [ ] Strong admin password; test accounts removed by the go-live reset
- [ ] Play Console: listing, screenshots, Data safety form (location, camera, photos), content rating, app signing key backed up
- [ ] Rollback plan: keep the previous APK/AAB and the previous server build; migrations only add (never drop) during rollout
- [ ] One-page guide for sellers (Open Shift, sell, Close Shift) and for the admin (allocate, attendance, payroll)
