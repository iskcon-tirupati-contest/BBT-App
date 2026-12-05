# BBT Tirupati — Gap Analysis & Build Roadmap

_Written 2026-12-05 from a review of `backend/src/main.ts`, migrations 001–004, the Android `ui/screens/live/*` screens and `web/app.js`._
_Who does what: Claude writes the code and tests. Cursor builds, deploys and installs on phones._

## What is solid (keep it)
- **Ledger model:** every stock change goes through `move()`, which checks for enough stock (`quantity>=-delta`, `CHECK quantity>=0`) and writes to `inventory_movements`.
- **Idempotency:** `operation()` uses `requestId`, an advisory lock and a payload hash.
- **Shift rules enforced in the DB:** triggers allow only one open shift per stall, lock membership once a shift opens, and snapshot incentive rates.
- **Sales:** each sale is atomic and checks the open shift, shift membership, price and stock. Line prices and titles are stored with the sale.
- **Android:** a seller POS with a pending-sale outbox, and an admin shell for staff, shifts, books and stalls.

## Defects found (fix first)
| # | Issue | Where | Impact |
|---|-------|-------|--------|
| D1 | Day filters use `created_at::date`, which is the DB server's day (UTC), not the IST day | `seller/dashboard`, `sales/mine`, `reports/seller-performance` | Sales between 00:00 and 05:30 IST land on the wrong day. The dashboard computes "today" in IST but then compares it with UTC dates. |
| D2 | `/books` and `/stock` show the newest price even when it starts in the future (`effective_from` is not checked against today). `books/price` also overwrites `books.price_paise` straight away. | price subqueries in GET routes, `setBookPrice` | The screen shows one price and the sale charges another. |
| D3 | A transfer can carry only **one book**. | `POST /transfers` | Restocking a stall with 40 titles needs 40 separate transfers. The schema already allows several lines per transfer. |
| D4 | No backend tests in the repo. The 45-case suite was a one-off script on the server. | — | Any refactor is risky. |
| D5 | `main.ts` is 54 KB written as dense one-line handlers. | backend | Hard to review and easy to break. |
| D6 | Expired sessions are never deleted. Lists like `/stock` and `/sales` have no pagination. | backend | Slow growth over time. |
| D7 | Old Room prototype code is still in the app but never used (`BbtNav`, `SellerScreens`, `BbtRepository`, `RoleSelectScreen`, `admin/AdminScreens`, `data/local/*`). | Android | Confusion and a bigger app. |

## Missing for a working godown + stalls system
**Inventory (core):**
1. **Multi-line dispatch "challan"** from godown to stall, with a printable or shareable number. The stall receives it line by line and records any shortfall.
2. **Returns from stall to godown** (`return` already exists as a movement kind in the schema but has no endpoint). Transfers between stalls go through the same flow.
3. **Stock adjustments** for damage, loss or correction, with a required reason and an admin-only check.
4. **Physical stock count (audit):** take a snapshot, enter counted quantities, review the differences, then post the approved differences as adjustments.
5. **Godown receipts** of new supply, with several lines and a supplier or invoice reference.
6. **Movement ledger API:** the history for one book at one location, with a running balance.

**Sales:**
7. **Void or return a sale** within an open shift: stock goes back and a reversing payment is recorded. No deleting.

**Reports for the admin:**
8. Stall sales by day, title and payment method; stock value per location; low-stock list by stall with reorder suggestions from sales velocity; shift cash differences.

**Staff and roles:**
9. Bulk staff onboarding (CSV through web/API). Reduce the roles shown in the UI to super_admin and staff, plus a godown keeper.
10. **Godown screens on Android:** receive, dispatch, returns inbox and stock count. The admin should be able to do all of them.

## Build order (each phase is one commit, with tests)
- **P0: Foundation.** A local test harness: a throwaway Postgres 14 cluster plus `node --test` against the real API. Port the 45 scenarios into it. Split `main.ts` into readable modules with no change in behaviour. Fix D1, D2 and D6.
- **P1: Inventory core.** Items 1–6: new migration `005_inventory_ops` and the APIs, all idempotent and written to the ledger.
- **P2: Android godown/admin UI.** Item 10, plus a challan-receive screen for stall staff. Remove the dead code (D7).
- **P3: Sale void/return (item 7) and admin reports (item 8).**
- **P4: Staff onboarding and role simplification (item 9).** Then pilot at the GT stall.

## Guardrails (unchanged)
- No invented prices. Unpriced books stay unsellable.
- No fake production sales. Run tests against a temporary database only.
- Only add migrations. Never rewrite opening stock.
