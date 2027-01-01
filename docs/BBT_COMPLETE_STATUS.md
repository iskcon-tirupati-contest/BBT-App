# BBT Tirupati — Complete Status Document

**Purpose:** Handoff / consultation brief for further improvements (Claude or other).  
**Date:** 2026-12-05  
**Product:** ISKCON Tirupati BBT book inventory + stall sales (Android + NestJS API + web admin)  
**Local repo:** `/home/radha/BBT-Application`  
**GitHub:** `iskcon-tirupati-contest/BBT-App`  
**Branch:** `main` (single branch going forward)  
**Latest commit (as of consolidate):** `b7e0a6c`

### Collaboration split
| Agent | Owns |
|-------|------|
| **Claude Code** | Major code writing in `/home/radha/BBT-Application` on `main` only |
| **Cursor Auto** | Build APK, test (temp DB / API), install/deploy to physical phone, server deploy (`pm2`) |

Claude must **not** run gradle/adb/phone install/server deploy loops. When code is ready, Claude hands off to Cursor with a short “HANDOFF TO CURSOR” note. See `CLAUDE.md`.

---

## 31 Dec 2026: team feedback, version 2.15.0
- Stock: add, clear, change quantity per place, with history (who, from, to). A closed shift suggests the next restock.
- Reports by stall, staff and book, with PDF and print; each seller can print their own day.
- More time: a seller asks, a super admin approves. The approved time is shown separately; no pay rule is attached to it.
- Roles: `allocation_manager` (shown as "Stall manager") only allocates and sees the staff list; `full_access` gives a person all sections. `stall_manager` is shown as "Stall in-charge".
- The web admin can be installed as an app from Chrome or Edge.
- Prices: `price_paise` is the minimum (15% below) and `max_price_paise` the normal price. Stalls may sell between them; the online store charges the maximum.
- 2.16.0: the app admin can open or close a shift for someone (Allocate, Attendance), find any bill, take a return or void it (Reports, Bills) and set online store details of a book. The web admin can take returns. The per-shift incentive rate and approval left the web admin: pay comes only from Payroll.
- 2.17.0: Inventory has a Stalls tab in the app and web admin: every stall with titles, books and value; open one to change a count or add stock.
- 2.18.0: the stock screen (app and web) also sets a book's minimum and maximum price; a price belongs to the book, the same at every stall. The web admin updates in place after a save instead of reloading the page.
- 2.19.0: filters on the stock and book lists (app and web): no minimum price, no maximum price, no barcode, no quantity, languages, with the chosen ones as closable pills.
- 31 Dec 2026: SP stall stock set from its Tally list (149 titles, 907 books); 50 unpriced SP titles got only a maximum price from that list. They cannot be sold until a minimum price is set.
- 2.20.0: Scan round (scan a book, tap its title, next; camera stays open) in the app and web admin; a seller who scans an unknown barcode picks the book once and it is linked for every stall; admin sees and undoes recent links.
- 2.21.0: stall stock list has a scan button on every book (pale = no barcode, dark = done), in the app and web admin; after a scan the list, filters and scroll stay. App: foldable stall banner with symbol buttons, quantity and price in place of SKU, slimmer top bar.
- 2.22.0: checkout pays Online (Razorpay), Offline (the stall's own QR picture, seller presses Received), Cash or Mixed. One QR picture per stall, uploaded under Stalls in the app and web admin (migration 026). EMI hidden: set `EMI_ENABLED=true` in the server settings to bring it back. Reports show Offline QR money apart from Online.
- 2.23.0 (1 Jan 2027): language button inside the search box (3 per row) apart from the filters; QR screen no longer shows "didn't reach the server" while the request is on its way, and keeps the QR it drew; closing a shift with books in the cart offers to clear it; seller Performance = month card, sales by date as tables, attendance calendar, incentive per day with the split; same split and tables in the admin staff report (app, web); new icon; code shrinking on (keep each release's mapping.txt in git-ignored data/mappings).
- 2.24.0 (1 Jan 2027), Quick Sell: the seller app opens on a wall of book tiles in the order of the stall's own sales (Top 12, then languages); one tap adds a book, Cash / Online / Offline under the thumb. Cash and Offline sales are kept on the phone for 10 seconds (Undo), then sent; they also wait there without network, and a shift or login cannot be closed before they are sent. Menu: Sell, Bills, Stock, My page. Stock has "Ask for stock" and "Finishing first". Order: `stall_sales_history` (SP: Nov-Dec 2026) plus app sales up to yesterday; the admin can keep up to 12 books on top per stall and set cover photos from the stall's book list (app and web). Tiles sell at the maximum price; the part above the minimum is recorded as donation unless given as gift or discount. Prices up to ₹1,00,000. The version before this is the branch `before-quick-sell-2.23.0`.
- 2.24.1 (1 Jan 2027): who has closed their own shift cannot sell any more, even while the stall stays open for the others (server and app). Sales made before closing and sent later, and Razorpay payments already made, still count.
- 2.25.0 (1 Jan 2027, app only): Sell page outside a shift is its own page (no shift allocated, starts at, not opened, closed) without search or scan; Open Shift and Close Shift sheets at the bottom with Now / Later (asked again after 30 minutes, never during a sale); new allocations show up by themselves; the phone's keyboard no longer opens over the books or the shift camera.
- 2.26.0 (1 Jan 2027): My page is now My Profile with three swiping tabs: My Performance (earnings card, this month / last month / chosen months, books I sold, how the incentive grew, attendance calendar last; a tap on a day opens its record: shift, every book at each stall, incentive), Books to Check (packs to count) and My Details. Sell shows only Find a book and Scan during a shift, and "Hare Krishna, <name>" outside one. Server: a one-day `/me/report` also gives the books per stall (`stalls`).
- Test places P10, P15, Test Stall A/B/C and Test Godown are switched off with zero stock.

## 1. One-line summary

Production inventory (1 godown + 15 stalls, ~194,810 books) is live behind `https://api.brihatmridangavidyalaya.com`. A single Android app (**BBT Tirupati**) now routes **super_admin → AdminShell** and **staff/seller → seller POS**. Super-admin mobile UI and seller cart/history/performance are implemented; **real employee roster and shifts are not yet populated** (only sample accounts). Latest installed APK: **1.3.1** (`versionCode` 5). Work lives on **`main`**.

---

## 2. Goals & product direction (current intent)

- **One app for all roles** (not separate seller/admin apps).
- Near-term roles: **`super_admin`** and **staff** (staff maps to backend roles `seller` / `stall_manager` / `godown_manager`).
- Super admin must: allocate/deallocate staff↔stalls, view godown + stall stock, manage shifts, staff, stalls, books/prices.
- Staff must: sell (multi-line cart), receive stock, see own sales/history/performance/incentives — only when on an **open shift** they are assigned to.
- **Do not invent prices.** Unpriced books stay visible but unsellable.
- **Do not fake production sales** during tests; use temp DB for scenario tests.
- Preserve opening stock totals; do not drop prod DB.

---

## 3. Deployment & infrastructure

| Item | Value |
|------|--------|
| Public API | `https://api.brihatmridangavidyalaya.com` |
| Public web admin | `https://brihatmridangavidyalaya.com/` (proxied to `bbt-web`) |
| App server | AWS Lightsail `13.205.45.65` (SSH key: `/home/radha/Documents/BBT-App.pem`) |
| Server path | `/home/ubuntu/apps/bbt-app` |
| Process manager | PM2: `bbt-api` (Nest on `127.0.0.1:4000`), `bbt-web` (static/portal on `:3000`) |
| DB | PostgreSQL on same host (`bbt_app` / user `bbt_app_user`) — `DATABASE_URL` in server env / `/tmp/bbt_prod_database_url` |
| Migrations | `backend/migrations/001` … `004_employee_incentives` |
| Contest site (separate) | `iskconcontest.org` on `3.7.145.44` — **not** the BBT inventory system |

**Note:** Server git working tree is often behind local; backend changes were frequently **rsync’d + `npm run build` + `pm2 restart bbt-api`**. Local branch is ahead of origin; admin 1.3.x changes not fully committed/pushed.

---

## 4. Production data state (as of 2026-12-05)

### Locations
- **1 godown:** `BBT MAIN` — **186,528** units
- **15 stalls:** `7th Mile, GT, KPM, KPT, PAT, PKN, PPV, RTC, SKHT, SP, SPL, SVC, SVM, VSR, ZOO` — **8,282** units combined
- Combined opening-style total tracked historically as **194,810**

### Catalog
- Active books ~**1173**
- Unpriced (effective STANDARD price ≤ 0) ~**660** (many may have zero stall stock)
- PhonePe / UPI QR codes: **27** (books-purpose QRs mapped per stall)

### Staff (production — incomplete roster)
| Username | Role | Stall assignment | Notes |
|----------|------|------------------|-------|
| `bbt_admin` | `super_admin` | none | Primary admin |
| `seller_gt` | `seller` | GT | Sample seller only |

### Shifts / sales
- **No production shifts** created yet
- **No production sales** yet
- Global incentive rule exists: **400 bps (4%)** from `2026-01-01`

### What is NOT in the system yet
- Real Tirupati employee names / phones / stall assignments
- Daily shift schedules
- Historical sales (greenfield after inventory import)

---

## 5. Credentials (current)

| Account | Username | Password | Use |
|---------|----------|----------|-----|
| Super admin | `bbt_admin` | `admin123` | Android admin + web portal |
| Sample seller | `seller_gt` | `SellerDemo1234!` | Android seller @ GT |

Password hashing: scrypt `salt:hex` (not bcrypt). Login is case-insensitive on username; passwords trimmed on Android client.

**Separate system:** `iskconcontest.org` user phone `9390232763` password was reset to `bhargavi123` (bcrypt) — unrelated to BBT app auth.

---

## 6. Architecture

```
Android (com.iskcon.bbt)
    └── LiveScreen (MainActivity entry)
          ├── Login (BBT Tirupati)
          ├── role == super_admin → AdminShell
          └── else → Seller bottom nav

HTTPS → api.brihatmridangavidyalaya.com → Nginx → bbt-api :4000 → PostgreSQL

Web portal → brihatmridangavidyalaya.com → bbt-web :3000 → same API
```

### Backend stack
- NestJS single controller: `backend/src/main.ts`
- Auth: bearer sessions, 12h expiry, SHA-256 token hash in `sessions`
- Mutating ops use idempotent `operation_requests` + `requestId` (UUID) + payload hash
- Inventory moves atomic; sales require open shift + membership + priced lines + stock
- Incentives: rate snapshot at **shift open** (`shift_member_rates`); equal sales-credit split at **shift close**

### Android stack
- Kotlin + Jetpack Compose Material3
- Live API client: `HttpsURLConnection` in `LiveApi.kt` (no Retrofit yet)
- Theme: maroon / saffron / gold / cream (`Theme.kt`)
- Signing: `keystore.properties` → `/home/radha/bbt-signing/bbt-release.jks`
- Session persistence (1.3.1+): SharedPreferences `bbt_auth` (token + profile); pending sale outbox in `live_pending`

### Orphan / legacy (not entrypoint)
- Room local prototype: `BbtNav`, `SellerScreens`, `BbtRepository` — **not** used by `MainActivity`
- Entry is **only** `LiveScreen`

---

## 7. Android app — current UX

### Login
- Brand: **BBT Tirupati** / subtitle `ISKCON Tirupati · Inventory & Sales`
- Password eye toggle
- Clearer 401 messages (“Invalid username or password”)
- Restores saved session on launch (until Logout or 401)

### Super Admin (`AdminShell`)
Bottom nav: **Home | Stock | Staff | Shifts | More**

| Area | Capabilities |
|------|----------------|
| Top bar | Username + **Logout** (always visible) |
| Home | `/admin/overview` metrics; stall list with stock + staff counts; quick links |
| Stock | Filter All / Godown / each stall; search title/sku/isbn/language |
| Staff | Create staff; allocate/deallocate stalls; activate/deactivate |
| Shifts | Create schedule; assign members; open; close (cash/UPI counts) |
| More → Books | Search; set price; edit title/language/sku/isbn; create book |
| More → Stalls | Add location; rename; activate/deactivate |
| More → Profile | Identity + Logout |

### Staff / Seller UI
Bottom nav: **Home | Sell | Stock | Reports | Profile**

| Area | Capabilities |
|------|----------------|
| Home | Stall picker, shift status banner, today’s metrics, Record New Sale |
| Sell | Search; multi-line cart; Cash/UPI+PhonePe QR; confirm; server totals; idempotent outbox |
| Stock | Stall stock + receive pending transfers |
| Reports | Sales history (`/sales/mine`), performance chart (`/reports/seller-performance`), incentives |
| Profile | Pending txn retry/resolve, Logout |

**Sales gating (explicit, not silent):** no stall / no open shift / not assigned / wrong role → banner + disabled checkout.

---

## 8. Backend API catalog (authoritative)

Base: `https://api.brihatmridangavidyalaya.com`  
Auth header: `Authorization: Bearer <token>`  
Unless noted, mutating `operation()` endpoints require `requestId` (UUID).

### Auth / me
- `POST /auth/login` `{username,password}` → `{token,id,role,username,displayName,employeeCode}`
- `POST /auth/logout`
- `GET /me`
- `GET /health`

### Admin overview
- `GET /admin/overview` (super_admin) → locations, stockUnits, staffByRole, shiftsByStatus, books, stalls[]

### Locations
- `GET /locations`
- `POST /locations` `{name,kind}` — **no** requestId
- `POST /locations/active` `{requestId,locationId,active}`
- `POST /locations/rename` `{requestId,locationId,name}`

### Books / prices
- `GET /books` (includes `effective_price_paise`, godown/stall qty)
- `POST /books` — no requestId
- `POST /books/price` `{requestId,bookId,pricePaise,effectiveFrom}`
- `POST /books/update` `{requestId,bookId,title?,language?,sku?,isbn?,active?}`
- `GET /reports/unpriced-stall-stock`

### Stock / transfers
- `GET /stock` (includes `isbn`, `effective_price_paise`)
- `POST /receipts` godown receive (godown_manager or super_admin via access bypass)
- `POST /transfers` godown→stall dispatch
- `GET /transfers`
- `POST /transfers/receive`

### Staff
- `POST /staff` `{username,password,role,displayName?,employeeCode?,locationIds[],incentiveRateBps?}`  
  - `role` may be `staff` → stored as `seller`  
  - password length ≥ 12 on create  
  - `locationIds` may be empty
- `GET /staff`
- `POST /staff/locations` `{requestId,staffId,locationIds[]}` replace assignments
- `POST /staff/active` `{requestId,staffId,active}`
- `POST /staff/incentive-rate` `{requestId,staffId,rateBps|null}`

### Shifts / incentives / QR
- `GET /shifts`
- `POST /shifts` schedule
- `POST /shifts/members`
- `POST /shifts/open` (snapshots rates)
- `POST /shifts/close` `{requestId,shiftId,countedCashPaise,declaredUpiPaise,notes?}`
- `POST /daily-closings`
- `POST /incentive-rules`
- `GET /incentives` / `POST /incentives/approve`
- `GET /incentives/estimate?shiftId=`
- `GET|POST /payment-qr-codes`

### Sales / seller reporting
- `POST /sales` `{requestId,locationId,shiftId,paymentMethod:cash|upi,qrCodeId?,lines:[{bookId,quantity}]}` → `{id,totalPaise}`
- `GET /sales` (location-scoped, last 500)
- `GET /sales/mine?from&to&locationId`
- `GET /sales/:id` (seller: own only; stall_manager: stall; admin: all)
- `GET /seller/dashboard?locationId=`
- `GET /reports/seller-performance?from&to`

### Imports (admin / web)
- Full staging pipeline: `/imports`, `/imports/stage|preview|validate|approve|apply|reject`

---

## 9. Business rules (do not break)

1. **Sale** requires: actor `seller|stall_manager`, location access, **open** shift, **shift membership**, unique books in lines, price > 0 as of shift `business_date`, sufficient stock, UPI→valid stall QR `purpose=books`.
2. **Unpriced** → `400 Selling price not configured for <title>` (before stock deduction).
3. **Idempotency:** same `requestId` + same actor/op/payload → replay response; mismatch → `409 Request ID reused`.
4. **Incentives:** equal split of shift gross among members; per-member `rate_bps` from snapshot at open (employee override or global rule); never recompute historical with current rate.
5. **Personal recorded sales** (`seller_id`) ≠ **allocated credit** (equal share) — UI must not double-count.
6. Opening stock / reconciliation tools exist under `tools/` (`onboard_inventory.py`, `reconcile_products.py`) — keep Excel/credentials out of git.

---

## 10. Testing done

### Temp-DB seller suite (45/45)
Isolated DB `bbt_seller_tmp_*` on app server, API on `:4107`. Covered:
- No open shift / not assigned / assigned open
- Multi-line cash + UPI
- Insufficient stock, unpriced block
- Idempotent retry + conflict
- Sales mine + unauthorized detail
- Equal credit, override rate snapshot vs post-open rate change
- Close → final/approved incentives

Results file: `/home/radha/Desktop/BBT-Launch/bbt_seller_test_results.json`

### Production
- Admin overview smoke OK after deploy
- Android login/install verified on physical device (I2219)
- **No fake prod sales** created for testing

---

## 11. APK / versions

| Version | versionCode | Path | Notes |
|---------|-------------|------|--------|
| 1.1.0 | 2 | `Desktop/BBT-Launch/BBT-1.1.0-release.apk` | Earlier seller live screen |
| 1.2.0 | 3 | `BBT-1.2.0-release.apk` | Full seller nav + cart |
| 1.3.0 | 4 | `BBT-1.3.0-release.apk` | Super admin shell |
| **1.3.1** | **5** | **`BBT-1.3.1-release.apk`** | **Logout top bar + session persistence** |

Package ID: `com.iskcon.bbt` (upgradeable installs with same signing key).

---

## 12. Git / sync status (important for Claude)

| Location | State |
|----------|--------|
| Local HEAD commit | `f0fc452` — seller workflow + reporting APIs |
| Local uncommitted | Admin UI files, session persistence, logout UX, backend admin endpoints, version 1.3.1 |
| Origin | Branch ahead by ≥1; admin work may not be pushed |
| Server checkout | Often still at `78e05b6` in git, but **running API includes rsynced admin endpoints** |

**Recommendation before more work:** commit + push local admin/seller fixes; sync server repo to same commit.

---

## 13. Key source files

### Backend
- `backend/src/main.ts` — all HTTP APIs
- `backend/migrations/001_initial.sql` … `004_employee_incentives.sql`
- `backend/src/bootstrap-admin.ts`

### Android (live)
- `MainActivity.kt` → `LiveScreen`
- `ui/screens/live/LiveScreen.kt` — login, routing, session restore
- `LiveApi.kt`, `LiveSession.kt`
- Seller: `LiveHomeTab`, `LiveSellTab`, `LiveStockTab`, `LiveReportsTab`, `LiveProfileTab`
- Admin: `AdminShell`, `AdminHomeTab`, `AdminStockTab`, `AdminStaffTab`, `AdminShiftsTab`, `AdminBooksTab`, `AdminStallsTab`
- `ui/theme/Theme.kt` — brand colors

### Web
- `web/app.js`, `web/index.html`, `web/style.css` — browser admin portal (parallel to Android admin)

### Tools / launch pack
- `tools/onboard_inventory.py`, `tools/reconcile_products.py`
- `/home/radha/Desktop/BBT-Launch/` — APKs, ADMIN_INSTRUCTIONS, reports, screenshots

---

## 14. Known gaps / improvement candidates

1. **Real staff onboarding** — import/create all Tirupati employees + stall allocations.
2. **Shift operations UX** — simplify times for IST; bulk open/close; validation messages.
3. **Role model simplification** — product wants “superadmin + staff”; backend still has seller/stall_manager/godown_manager/auditor.
4. **Godown transfer UI on Android admin** — API exists; admin mobile stock view is read-heavy; dispatch/receive may need first-class admin actions.
5. **Commit/push/deploy alignment** — avoid rsync-only drift.
6. **Seller still sample-only** — cannot demo full sell flow on prod until shift opened with assigned staff.
7. **660 unpriced books** — price only when known; don’t invent.
8. **Offline / MVVM / Retrofit** — not adopted; Compose + direct HTTPS only.
9. **Session length** — 12h server sessions; client persists token until logout/401.
10. **Web + Android feature parity** — web portal still useful; Android admin catching up.
11. **Password policy** — create-staff requires 12+ chars; admin password was shortened to `admin123` via DB update (login allows it).
12. **Automated device UI tests** — manual/adb only so far.

---

## 15. Suggested next build order

1. Commit & push all local 1.3.1 work; deploy from git on server.
2. Load real employee list → create staff → allocate stalls.
3. Admin: open today’s shifts per stall with members.
4. Pilot sell on one stall (GT) with real priced SKUs.
5. Harden staff-only UX (hide admin concepts; clearer shift onboarding).
6. Address unpriced stall-critical SKUs via admin Books / web Unpriced report.

---

## 16. Quick commands

```bash
# API health
curl -sS https://api.brihatmridangavidyalaya.com/health

# SSH app server
ssh -i /home/radha/Documents/BBT-App.pem ubuntu@13.205.45.65

# Restart API after sync
cd /home/ubuntu/apps/bbt-app/backend && npm run build && pm2 restart bbt-api

# Install APK
adb install -r /home/radha/Desktop/BBT-Launch/BBT-1.3.1-release.apk
```

---

*End of status document.*
