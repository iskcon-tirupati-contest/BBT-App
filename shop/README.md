# brihatmridangavidyalaya.com: online book store + admin console (Phases 25–26)

One domain, one Node server (`web/server.cjs`, pm2 `bbt-web`, 127.0.0.1:3000), one API, one database:

```
brihatmridangavidyalaya.com/          → online book store for the public   (files in shop/)
brihatmridangavidyalaya.com/admin/    → admin console, same features as the Android admin (files in web/admin/)
brihatmridangavidyalaya.com/api/*     → BBT API (bbt-api :4000), path without /api
Android app (admin + sellers) → api.brihatmridangavidyalaya.com (same API)
```

Same books, prices (STANDARD list), covers, stock ledger and Razorpay keys as the Android app.

## How an online order works
1. Customer browses, adds to cart (kept in the browser), fills contact + address.
2. `POST /shop/orders` re-checks live price and stock at the **shop location**, saves the order as
   `pending_payment` and creates a Razorpay order. Nothing leaves the shelf yet.
3. Razorpay Checkout (UPI, cards, net banking). Payment is confirmed by the signed checkout response (`/verify`),
   the webhook (`payment.captured` / `order.paid`) or polling: any one is enough.
4. On confirmation stock leaves the shop location (`online_sale`) and the order is `paid`.
   If stock ran out meanwhile it is `needs_review` (admin: Retry after restocking, or Cancel + refund).
5. Staff (website /admin → Online orders, or Android → More → Online) mark packed → shipped (courier + tracking) → delivered.
6. Cancel puts the books back (`online_cancel`) and marks a refund due; refund in Razorpay, then "Refund done".

## Server settings (backend `.env`)
| Variable | Default | Meaning |
|---|---|---|
| `SHOP_LOCATION_ID` | first active godown by name | Location online orders are packed from (BBT MAIN) |
| `SHOP_SHIPPING_PAISE` | `6000` (₹60) | Flat delivery charge |
| `SHOP_FREE_SHIPPING_PAISE` | `99900` (₹999) | Free delivery at or above this cart value |

Razorpay dashboard → Webhooks → existing URL `https://api.brihatmridangavidyalaya.com/webhooks/razorpay`:
also tick **payment.captured** and **order.paid**. Auto-capture on (the server also captures authorised payments).

## nginx
`brihatmridangavidyalaya.com` already proxies to `127.0.0.1:3000`; keep it, and pass the client IP:
```nginx
location / { proxy_pass http://127.0.0.1:3000; proxy_set_header Host $host; proxy_set_header X-Real-IP $remote_addr; client_max_body_size 4m; }
```
(`client_max_body_size` lets the admin upload book covers.)

## Before go-live
- Fill `STORE.phone` / `STORE.email` at the top of `shop/shop.js`; check the address and the policy pages.
- Feature titles for the store home page: admin → Books → a book → Online store.
- Only titles with a price above zero are listed. Covers make the store look much better.
