# BBT Tirupati online book store (Phase 25)

Public website where customers buy books. It runs on the **same backend and database** as the Android app:
same books, prices (`STANDARD` price list), covers and stock ledger.

```
Browser ──> shop.<domain> ──nginx──> bbt-shop (shop/server.cjs, :3100) ──/api/shop/*──> bbt-api (:4000) ──> PostgreSQL
Android / web admin ───────────────────────────────────────────────────────────────> bbt-api (same API)
```

## How an order works
1. Customer browses `/shop/books`, adds to cart (kept in the browser), fills contact + address.
2. `POST /shop/orders` re-checks live price and stock at the **shop location**, saves the order as
   `pending_payment` and creates a Razorpay order. Nothing leaves the shelf yet.
3. Razorpay Checkout (UPI, cards, net banking) opens. Payment is confirmed three ways (any one is enough):
   the signed checkout response (`/verify`), the webhook (`payment.captured` / `order.paid`), or polling.
4. On confirmation stock moves out of the shop location (`online_sale` in `inventory_movements`) and the order is `paid`.
   If stock ran out in between, the order is `needs_review` (admin: Retry after restocking, or Cancel + refund).
5. Staff (web admin → **Online orders**, or API) mark it packed → shipped (courier + tracking no.) → delivered.
   Customer sees progress on the order page or **Track order** (order no. + mobile).
6. Admin cancel puts the books back (`online_cancel`) and marks a refund due; refund in the Razorpay dashboard, then press "Refund done".

## Server settings (backend `.env`)
| Variable | Default | Meaning |
|---|---|---|
| `SHOP_LOCATION_ID` | first active godown by name | Location online orders are packed from (BBT MAIN) |
| `SHOP_SHIPPING_PAISE` | `6000` (₹60) | Flat delivery charge |
| `SHOP_FREE_SHIPPING_PAISE` | `99900` (₹999) | Free delivery at or above this cart value |
| `RAZORPAY_KEY_ID` / `RAZORPAY_KEY_SECRET` | existing | Same keys as the stalls |
| `RAZORPAY_WEBHOOK_SECRET` | existing | Same webhook |

Razorpay dashboard → Webhooks → existing URL `https://api.krishnacontest.org/webhooks/razorpay`:
also tick **payment.captured** and **order.paid**. Make sure *auto-capture* is on (the server also captures authorised payments itself).

## Running it
```bash
pm2 start shop/server.cjs --name bbt-shop     # 127.0.0.1:3100, proxies /api/shop/* to 127.0.0.1:4000
```
nginx (example, new subdomain, e.g. `books.krishnacontest.org`):
```nginx
server {
  server_name books.krishnacontest.org;
  location / { proxy_pass http://127.0.0.1:3100; proxy_set_header X-Real-IP $remote_addr; proxy_set_header Host $host; }
}
```
then `certbot --nginx -d books.krishnacontest.org`.

## Before go-live
- Fill `STORE.phone` and `STORE.email` at the top of `shop/shop.js` and check the address.
- Read the policy pages (Shipping, Refunds, Terms, Privacy). Razorpay asks for these when it reviews a website.
- Mark home-page titles as featured: `POST /shop/admin/books {requestId, bookId, featured:true, description}`.
- Only titles with a price above zero are listed. Upload covers from the app's Books section for a richer store.
