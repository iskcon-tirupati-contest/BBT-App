# Phase 0 (testing prep, IN THE LIVE APP) handoff: crash reports, test data, go-live reset (app 2.9.1 / 30)

Decision: testing happens in the **live app on the live server** with test places, ₹1 test books and test accounts,
and live Razorpay at ₹1. Staging server / "BBT Test" build are kept in the repo but **not set up now**.

## What changed
- **Crash reporting (self-hosted)**: `CrashReporter.kt` (app), migration `015_client_errors.sql`, `src/client-errors.ts`
  (`POST /client-errors`, `GET /client-errors?days=`), Admin → Reports → **App errors**, privacy policy "Crash reports" section.
- `/health` returns `environment` (`BBT_ENV`, default `production`).
- **App flavors** in `app/build.gradle.kts`: `prod` (unchanged package, live API) and `staging` (unused for now).
  `app_name` and the API URL come from the flavor.
- **Test data script**: `backend/scripts/seed-test-data.mjs`, which runs against the live API. It creates Test Godown, Test Stall A/B/C,
  TST-001…010 (₹1), TST-099 (₹3,000 for one EMI test), stock and accounts t_auditor, t_godown, t_manager_a/b, t_seller1…4.
  It refuses to run twice.
- **Go-live reset**: `backend/src/golive-reset.ts` → `node dist/golive-reset.js` (dry run) / `--confirm=GO-LIVE`, for launch day only.
  Tests: `test/client-errors.test.mjs`, `test/zz-golive-reset.test.mjs` (runs last, on the temp DB).
- Docs: `docs/PRODUCTION_TEST_PLAN.md` (updated), `docs/testing/TESTER_GUIDE.md`, `docs/testing/bug-sheet-template.csv`.

## Please (Cursor): build and deploy only
1. `cd backend && npm install && npm test` (temp DB). Continue only if all pass, including zz-golive-reset.
   **Never run `golive-reset.js` against production.** That is the owner's launch-day step.
2. **Production deploy**: rsync backend, `npm run build && npm run migrate && pm2 restart bbt-api --update-env`;
   `curl https://api.krishnacontest.org/health` → migration 015, `"environment":"production"`.
3. **Test data**: on the server, `API_URL=https://api.krishnacontest.org ADMIN_USER=<admin> ADMIN_PASS=<…> SEED_PASSWORD=<new 12+ char password> node scripts/seed-test-data.mjs`.
   Send SEED_PASSWORD to the owner privately. Do not write it in the repo or the report.
4. **App**: `./gradlew assembleProdRelease bundleProdRelease` (fix trivial compile errors only and list them).
   Copy to `/home/radha/Desktop/BBT-Launch/` as `BBT-2.9.1.apk` / `BBT-2.9.1.aab`. Install on the phone.
5. Commit on `main`: `Phase 0: crash reports, test data + go-live reset, tester guide (2.9.1)`. Do not push.
6. Report: test count, /health output, seed output (without the password), build result, artifact paths, commit hash.
