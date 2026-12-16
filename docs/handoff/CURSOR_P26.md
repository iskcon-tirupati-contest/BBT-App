# Cursor handoff: Phases 25 + 26 together (online book store + krishnacontest.org/admin + Android 2.10.0)

Phase 25 was never deployed. This one handoff replaces `CURSOR_P25.md`; skip that file.
Do NOT do P25's old steps (no `bbt-shop` process, no `books.krishnacontest.org` subdomain).

## What changed (main @ d286328 + ed8bbec + this doc)
Backend (Phase 25)
- `backend/migrations/017_online_shop.sql`: shop_orders, shop_order_lines, inactive `online_shop` system staff,
  movement kinds `online_sale`/`online_cancel`, books.shop_featured/description.
- `backend/src/shop.ts` (ShopApi `/shop/*`), `main.ts` (registered), `checkout.ts` (webhook also settles shop orders
  on `payment.captured` / `order.paid`).
- `backend/test/shop.test.mjs` (fake Razorpay).

Website (Phase 26), one server `web/server.cjs` on 127.0.0.1:3000 (pm2 `bbt-web`)
- `/` → public store (files in `shop/`), `/admin/` → new admin console (`web/admin/`), `/api/*` → 127.0.0.1:4000.
- Old portal files deleted: `web/app.js`, `web/index.html`, `web/style.css`, `shop/server.cjs`.

Store design (Phase 27): `shop/shop.css`, `shop/shop.js`, `shop/index.html` (navy + gold theme, animations),
`shop/fonts/fetch-fonts.cjs`, `web/server.cjs` serves `/fonts/*.woff2`, `backend/src/shop.ts` search ignores diacritics.

Android (Phase 26)
- `OnlineOrders.kt`, More → "Online" chip (AdminTab.Orders). Version 2.10.0 (versionCode 32).

## Please (build + deploy only)
0. Back up the server's current web folder first (it may have admin edits that are not in git):
   `cp -r /home/ubuntu/apps/bbt-app/web /home/ubuntu/backups/web-$(date +%F)`
   Then diff it against the repo's `web/` and report any server-only changes to Claude (do not merge them yourself).
   Also take a DB backup before migrating (`pg_dump`, as in earlier phases).
1. Locally: `cd backend && npm ci && npm test` (all green, including shop.test.mjs). Stop if anything fails.
2. Server: pull/rsync the repo; it must include `backend/`, `shop/` and `web/` (with `web/admin/`).
3. `cd backend && npm ci && npm run build && npm run migrate && pm2 restart bbt-api`
   (migrate must report 017_online_shop applied).
4. Store fonts (Phase 27 premium theme): on the server run `node shop/fonts/fetch-fonts.cjs`
   (downloads 12 small .woff2 files into `shop/fonts/`, skips ones already there; re-run after any rsync that deletes them).
   Then `pm2 restart bbt-web && pm2 save` (`bbt-web` must run `web/server.cjs`; it reads `../shop` next to it).
   If a `bbt-shop` process exists from an earlier attempt: `pm2 delete bbt-shop && pm2 save`.
5. nginx, `krishnacontest.org` server block: keep `proxy_pass http://127.0.0.1:3000;` and add
   `proxy_set_header X-Real-IP $remote_addr;` and `client_max_body_size 4m;` → `nginx -t && systemctl reload nginx`.
6. Optional backend `.env`: `SHOP_LOCATION_ID=<BBT MAIN location id>` (default: first active godown by name),
   `SHOP_SHIPPING_PAISE=6000`, `SHOP_FREE_SHIPPING_PAISE=99900`. Restart bbt-api if changed.
7. Razorpay dashboard → Webhooks → existing `https://api.krishnacontest.org/webhooks/razorpay`:
   tick `payment.captured` and `order.paid` (keep existing events). Needs the user's login; ask them to do it.
8. Smoke checks (read-only, no test orders on production):
   - `curl -s https://krishnacontest.org/api/shop/config` → JSON with the Razorpay key id
   - `curl -sI https://krishnacontest.org/` → 200; `curl -sI https://krishnacontest.org/admin` → 301 to `/admin/`
   - https://krishnacontest.org/admin/ shows the login page
   - `curl -sI https://krishnacontest.org/fonts/jost-latin-400-normal.woff2` → 200, `content-type: font/woff2`
   - `curl -s 'https://krishnacontest.org/api/shop/books?q=bhagavad%20gita&pageSize=1'` → total > 0 (search ignores diacritics now)
9. Android: `./gradlew assembleRelease` (2.10.0), install on the admin phone, open More → Online.
10. Commit nothing extra; report results to the user.
