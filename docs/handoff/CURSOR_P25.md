# Cursor handoff: Phase 25, online book store (website + shared API)

What changed
- `backend/migrations/017_online_shop.sql`: shop_orders, shop_order_lines, `online_shop` system staff (inactive), movement kinds `online_sale`/`online_cancel`, books.shop_featured/description.
- `backend/src/shop.ts` (new ShopApi, `/shop/*`), `backend/src/main.ts` (registered), `backend/src/checkout.ts` (exports rzp helpers; webhook handles `payment.captured`/`order.paid` for shop orders).
- `backend/test/shop.test.mjs`: new tests (fake Razorpay /v1/orders).
- `shop/`: new storefront (server.cjs on :3100, index.html, shop.js, shop.css, logo.svg).
- `web/app.js`: admin "Online orders" page.

Please (build + deploy only)
1. `cd backend && npm ci && npm test` (all green, including shop.test.mjs)
2. On the server: pull/rsync, `cd backend && npm run build && npm run migrate && pm2 restart bbt-api`
3. `pm2 restart bbt-web`; `pm2 start shop/server.cjs --name bbt-shop && pm2 save`
4. nginx: add `books.krishnacontest.org` → `127.0.0.1:3100` with `X-Real-IP`, then certbot (see shop/README.md). Add the DNS A record first if missing.
5. Optional backend env: `SHOP_LOCATION_ID=<BBT MAIN id>` (default is the first godown by name).
6. Commit nothing extra; report the URL.
