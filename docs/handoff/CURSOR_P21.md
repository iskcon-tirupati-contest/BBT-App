# Phase 21 handoff: monthly salary + incentive (app 2.8.0 / 28)

## Rules (server, editable by admin)
- Shift credit: when a shift closes, every present member is credited **shift sales ÷ 2** (divisor configurable), whatever the team size.
- Month: credits add up per calendar month (shift business date, IST).
- Incentive: only the part above the **threshold ₹1,50,000** counts, at the employee's **incentive % (default 15%)**.
  Example: ₹1,60,000 credit → 15% × ₹10,000 = ₹1,500.
- Salary: fixed per employee (default **₹15,000**). Payslip = salary + incentive.
- Payslips are generated automatically for last month once all its shifts are closed (just after midnight on the 1st), or by the admin. Regenerating keeps paid payslips.
- Per-shift `incentive_paise` is now 0 (incentive is monthly). Old per-employee per-shift rates were reset to NULL (= default 15%).

## What changed
- New migration `014_payroll.sql`: `payroll_settings` (singleton), `staff.monthly_salary_paise`, `payroll_runs`, `payslips`; resets `staff.incentive_rate_bps`; makes sure an incentive rule exists.
- New `backend/src/payroll.ts`: `GET/POST /payroll/settings`, `POST /staff/pay`, `GET /payroll/me?month=`, `GET /payroll/staff/:id?month=`,
  `GET /payroll?month=`, `POST /payroll/generate`, `POST /payroll/paid`. Auto-generation timer every 10 min (off when `ATTENDANCE_SWEEP=off`).
- `attendance.ts` `closeShiftTx`: credit = sales ÷ divisor for each present member. `shared.ts` `computeShiftShare` uses the same rule for live figures.
- Tests: new `test/payroll.test.mjs`; `api.test.mjs` and `attendance.test.mjs` assertions updated for ÷2.
- App: new `Payroll.kt` (seller month earnings card on Home, Sales → "Salary & incentive" with month switcher and payslip;
  admin More → Payroll with rules editor, per-staff salary/% editor, generate payslips, mark paid; pay card on Staff profile).
  Admin home quick action "UPI QRs" (duplicate of Stalls) replaced by "Payroll". Version 2.8.0 (28).

## Please (Cursor): build and deploy only (the user tests personally)
1. `cd backend && npm install && npm test`: deploy only if all pass; otherwise report the failure.
2. On the server: `npm run build && npm run migrate && pm2 restart bbt-api --update-env && curl https://api.krishnacontest.org/health` (expect migration 014).
3. `./gradlew assembleRelease bundleRelease` (fix trivial compile errors only and list them); install the 2.8.0 APK; copy APK + AAB to `/home/radha/Desktop/BBT-Launch/`.
4. Commit everything on `main`: `Phase 21: monthly salary + incentive (sales ÷ 2 credit, ₹1.5L threshold, 15%) (2.8.0)`. Do not push.
5. Report: test count, health output, build result, artifact paths, commit hash.
