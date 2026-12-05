# Cursor handoff — Phase 0 (backend fixes + test harness)

**Author:** Claude (code only; nothing below was run).
**Scope:** backend only. No Android change. No new migration.

## What changed
| File | Change |
|------|--------|
| `backend/src/main.ts` | **D1:** sale day filters in `/sales/mine`, `/seller/dashboard` and `/reports/seller-performance` now use `(created_at AT TIME ZONE 'Asia/Kolkata')::date` instead of the server's UTC date. |
| `backend/src/main.ts` | **D2:** the price subqueries in `/books`, `/stock`, `/admin/overview` and `/reports/unpriced-stall-stock` ignore prices whose `effective_from` is after today (IST). `POST /books/price` updates `books.price_paise` only when the new price is effective today or earlier. Sales already priced by the shift's `business_date`, so they are unchanged. |
| `backend/src/main.ts` | **D6:** `POST /auth/login` deletes expired sessions before creating a new one. |
| `backend/test/run-local.sh` | Creates a throwaway Postgres cluster in a temp folder, then runs migrate, bootstrap-admin, the API on port :4199 and `node --test`. It tears everything down afterwards and never touches production. |
| `backend/test/api.test.mjs` | 12 end-to-end scenarios: auth, session purge, receipt, dispatch, receive, the shift gating rules, cash and UPI sales, idempotency, insufficient stock, the unpriced block, the IST-day filter, the dashboard, close and approve incentives, future-dated price, and a ledger check that stock equals the sum of movements. |
| `backend/package.json` | Added `"test": "bash test/run-local.sh"`. |

## 1. Test locally (on the dev machine)
```bash
cd /home/radha/BBT-Application/backend
npm install
npm test
```
- Needs PostgreSQL 14 binaries at `/usr/lib/postgresql/14/bin`. Otherwise set `PG_BIN=...`. Ports 55432 and 4199 must be free (override with `PG_PORT` and `API_PORT`).
- Expected result: **12/12 pass**. If anything fails, paste the full output (it includes the tail of the API log) back to Claude. Don't patch around it.

## 2. Deploy (only after tests pass)
```bash
git add backend docs && git commit -m "Phase 0: IST day filters, effective-price fix, session purge, API test harness"
git push origin main
ssh -i /home/radha/Documents/BBT-App.pem ubuntu@13.205.45.65
cd /home/ubuntu/apps/bbt-app && git fetch && git checkout main && git pull --ff-only
cd backend && npm ci && npm run build && npm run migrate && pm2 restart bbt-api
```
- The server checkout is behind (`78e05b6`) and has files rsynced by hand. If `git pull` complains about local changes, run `git status` and `git stash` first, so the server ends up exactly at the pushed commit. That stops the drift.
- `npm run migrate` does nothing in this phase (there is no new migration). It's safe and keeps the routine the same for later phases.

## 3. Smoke test on production (read-only)
```bash
curl -sS https://api.krishnacontest.org/health
TOKEN=$(curl -sS -X POST https://api.krishnacontest.org/auth/login -H 'content-type: application/json' -d '{"username":"bbt_admin","password":"admin123"}' | jq -r .token)
curl -sS https://api.krishnacontest.org/admin/overview -H "Authorization: Bearer $TOKEN" | jq '.books,.stockUnits'
```
Expect `stockUnits.godown` = 186528 and `stall` = 8282, and the unpriced count unchanged (~660). **Do not create sales on production.**

## 4. Android
No rebuild needed. The app keeps working because the response shapes are unchanged.
