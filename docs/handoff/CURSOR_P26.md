# Cursor handoff: Phase 26, krishnacontest.org = store at / + admin at /admin (+ Android "Online" section)

What changed
- `web/server.cjs` rewritten: serves the store (`shop/`) at `/`, the new admin console (`web/admin/`) at `/admin/`, proxies `/api/*` → 127.0.0.1:4000 (binary-safe, for covers/photos).
- Old portal files removed: `web/app.js`, `web/index.html`, `web/style.css`, `shop/server.cjs` (no separate bbt-shop process any more).
- New `web/admin/{index.html,admin.js,admin.css}`: dashboard, online orders, sales (summary, bills, void, Razorpay review, cash differences), books & prices (edit, price, cover upload, barcodes, store featured/description), stock (by location, ledger, value, low, unpriced, barcode coverage), godown (receipts, challans, receive/close, adjustments, stock counts), staff (add/edit/profile/pay/switch off/history), stalls (add, rename, GPS pin, UPI QR), shifts (roster, allocate, open/close, attendance with photos, incentives), payroll, system.
- Android: `OnlineOrders.kt` + More → "Online" chip (AdminTab.Orders). Version 2.10.0 (32).
- Phase 25 backend (migration 017, shop.ts) is still to be deployed if not done.

IMPORTANT before deploying web/
- If the server copy of `web/` has changes that are not in git (your earlier admin work), copy them aside first:
  `cp -r /home/ubuntu/apps/bbt-app/web /home/ubuntu/backups/web-$(date +%F)` and tell Claude what they were.

Please (build + deploy only)
1. `cd backend && npm ci && npm test`
2. Server: pull/rsync repo (must include `shop/` and `web/admin/`), `cd backend && npm run build && npm run migrate && pm2 restart bbt-api`
3. `pm2 delete bbt-shop` (if it was started for Phase 25), `pm2 restart bbt-web && pm2 save`
4. nginx for krishnacontest.org: keep proxy to :3000, add `proxy_set_header X-Real-IP $remote_addr;` and `client_max_body_size 4m;`, reload nginx.
5. Razorpay dashboard: webhook events add `payment.captured`, `order.paid`.
6. `./gradlew assembleRelease` (2.10.0), install on the admin phone.
