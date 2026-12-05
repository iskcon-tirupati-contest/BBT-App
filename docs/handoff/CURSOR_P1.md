# Cursor handoff: Phase 1 (inventory core)

**Author:** Claude. Type-check passed (`tsc --noEmit`). I did not run the tests, the build or a deploy.
**Scope:** backend, plus a one-line Android change. Adds migration **005**.

## What changed
| File | Change |
|------|--------|
| `backend/src/core.ts` (new) | Shared helpers (pool, auth, operation, move, validators) moved out of `main.ts` as-is. Behaviour is unchanged. |
| `backend/src/inventory.ts` (new) | New `InventoryApi` controller, listed below. |
| `backend/src/main.ts` | Imports from `core.ts` and registers `InventoryApi`. The old `GET /transfers` and `POST /transfers/receive` now live in `inventory.ts`, with the same payloads and responses. |
| `backend/migrations/005_inventory_ops.sql` | Additive only. Adds columns to `transfers` (`kind`, `challan_no` identity, `notes`, `closed_*`) and `restored` to `transfer_lines`. New tables: `goods_receipts`, `stock_adjustments`, `stock_counts` (each with a lines table). Adds new movement kinds. Grants access to `bbt_app_user`. |
| `app/.../live/LiveStockTab.kt` | The pending-incoming list now hides closed challans and lines restored to source. |
| `backend/test/helpers.mjs`, `backend/test/inventory.test.mjs` (new) | 9 inventory scenarios and a ledger invariant check. |

### New endpoints (all writes take `requestId` and are idempotent)
- `POST /transfers/batch` takes `{sourceId,destinationId,lines:[{bookId,quantity}],notes?}`. Godown→stall is a **dispatch** (godown keeper). Stall→godown is a **return** (stall staff). Stall→stall is admin only. Returns `challanNo`.
- `POST /transfers/receive-all` takes `{transferId}`. `POST /transfers/close` takes `{transferId,notes,restoreToSource?}`: notes are required if anything is short, and `restoreToSource` is admin only.
- `GET /transfers?open=true` and `GET /transfers/:id`: lines now include title, sku, pending and location names.
- `POST /receipts/batch` takes `{locationId,supplier?,invoiceRef?,notes?,lines}`. `GET /receipts`.
- `POST /adjustments` (admin) takes `{locationId,reason:damaged|lost|found|correction|other,notes,lines:[{bookId,delta}]}`. `GET /adjustments`.
- Stock counts: `POST /stock-counts`, `POST /stock-counts/lines` with `{countId,lines:[{bookId,countedQty}]}`, `POST /stock-counts/approve` (admin), `POST /stock-counts/cancel`, `GET /stock-counts`, `GET /stock-counts/:id`.
- `GET /ledger?locationId&bookId&limit` returns movements with a running balance and `unrecordedOpening` (stock that was loaded before the ledger existed).

## 1. Test
```bash
cd /home/radha/BBT-Application/backend
npm install
npm test
```
Expected: **all tests pass**. That's 12 in `api.test.mjs` and 9 in `inventory.test.mjs`. On failure, send Claude the full output, including the API log tail, and don't patch around it.

## 2. Commit and push
```bash
cd /home/radha/BBT-Application
git add backend app/src/main/java/com/iskcon/bbt/ui/screens/live/LiveStockTab.kt docs/handoff/CURSOR_P1.md
git commit -m "Phase 1: multi-line challans, returns, goods receipts, adjustments, stock counts, ledger"
git push origin main
```

## 3. Deploy
```bash
ssh -i /home/radha/Documents/BBT-App.pem ubuntu@13.205.45.65
cd /home/ubuntu/apps/bbt-app && git status --short   # stash any rsync leftovers first
git pull --ff-only
cd backend && npm ci && npm run build
pg_dump "$DATABASE_URL" -Fc -f ~/bbt_pre_005_$(date +%F).dump   # backup before migration
npm run migrate && pm2 restart bbt-api
```
- If migrate fails because `inventory_movements_kind_check` doesn't exist, run `\d inventory_movements` in psql and send Claude the constraint name.

## 4. Production smoke test (read-only, no sales)
```bash
API=https://api.krishnacontest.org
TOKEN=$(curl -sS -X POST $API/auth/login -H 'content-type: application/json' -d '{"username":"bbt_admin","password":"admin123"}' | jq -r .token)
curl -sS $API/admin/overview -H "Authorization: Bearer $TOKEN" | jq '.stockUnits'   # expect godown 186528, stall 8282
curl -sS "$API/transfers?open=true" -H "Authorization: Bearer $TOKEN" | jq length
curl -sS $API/stock-counts -H "Authorization: Bearer $TOKEN" | jq length          # expect 0
psql "$DATABASE_URL" -c "SELECT version FROM schema_migrations ORDER BY 1"          # expect 001..005
```

## 5. Android
An optional rebuild picks up the `LiveStockTab` filter fix. The full godown/challan screens come in Phase 2, so a rebuild can wait until then.

## Report back to Claude
Paste the test summary line(s), the migrate output, and the smoke-test outputs.
