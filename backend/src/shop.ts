// Online shop (public website): catalogue, orders and Razorpay Standard Checkout, plus the admin side
// (orders to pack and ship). Same books, prices and stock ledger as the stalls.
//
// Flow: POST /shop/orders checks the cart against live prices and stock at the fulfilment location,
// stores the order as 'pending_payment' and creates a Razorpay order. The browser opens Razorpay Checkout;
// payment is confirmed by the signed checkout response (/verify), by the webhook, or by polling (/status).
// Only then does stock leave the shelf ('online_sale' movement). If stock is gone by then, the order is
// 'needs_review' for an admin (refund or restock), never silently lost.
import { Body, Controller, Get, Post, Headers, Param, Query, Req, Res, BadRequestException, ConflictException, ForbiddenException, NotFoundException, ServiceUnavailableException, HttpException } from '@nestjs/common';
import { createHmac, timingSafeEqual } from 'node:crypto';
import { existsSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { pool, uuid, str, auth, admin, operation, move, tx, num } from './core';
import { onlineOrderPaid } from './notifications';
import type { Actor, PoolClient } from './core';
import { rzp, rzpKey, rzpSecret, razorpayEnabled, razorpayMode } from './checkout';

const IST_TODAY = `(now() AT TIME ZONE 'Asia/Kolkata')::date`;
// The minimum price is what a seller may agree to at the stall. The online store always sells at the maximum (normal) price.
const PRICE = (b: string) => `greatest(coalesce((SELECT pp.price_paise FROM product_prices pp JOIN price_lists pl ON pl.id=pp.price_list_id
  WHERE pp.book_id=${b}.id AND pl.name='STANDARD' AND pl.active AND pp.effective_from<=${IST_TODAY} ORDER BY pp.effective_from DESC LIMIT 1), ${b}.price_paise), ${b}.max_price_paise)`;
const COVER_DIR = process.env.COVER_DIR || join(process.cwd(), 'uploads', 'covers');
const PAY_MINUTES = 60;
const MAX_LINE_QTY = 50;

const envPaise = (k: string, d: number) => { const v = Number(process.env[k]); return Number.isSafeInteger(v) && v >= 0 ? v : d; };
/** Flat delivery charge and the cart value above which delivery is free (paise). */
export const shippingRules = () => ({ flatPaise: envPaise('SHOP_SHIPPING_PAISE', 6000), freeAbovePaise: envPaise('SHOP_FREE_SHIPPING_PAISE', 99900) });
export const shippingFor = (subtotal: number) => { const r = shippingRules(); return subtotal >= r.freeAbovePaise ? 0 : r.flatPaise; };

let systemActor: Actor | null = null;
async function shopActor(c: PoolClient | typeof pool = pool): Promise<Actor> {
  if (systemActor) return systemActor;
  const r = (await c.query("SELECT id, role FROM staff WHERE username='online_shop'")).rows[0];
  if (!r) throw new ServiceUnavailableException('Online shop is not set up (run migrations)');
  return (systemActor = r);
}

/** Where online orders are packed from: SHOP_LOCATION_ID, else the first active godown. */
async function shopLocation(): Promise<string> {
  const fixed = process.env.SHOP_LOCATION_ID;
  if (fixed) return uuid(fixed);
  const r = (await pool.query("SELECT id FROM locations WHERE kind='godown' AND active ORDER BY name LIMIT 1")).rows[0];
  if (!r) throw new ServiceUnavailableException('Online shop has no stock location');
  return r.id;
}

// ---------- small validators ----------
const opt = (v: any, max: number) => (typeof v === 'string' && v.trim() ? v.trim().slice(0, max) : null);
function phone(v: any): string {
  const d = String(v ?? '').replace(/\D/g, '').replace(/^(91|0)(?=\d{10}$)/, '');
  if (!/^[6-9]\d{9}$/.test(d)) throw new BadRequestException('Enter a valid 10-digit mobile number');
  return d;
}
function email(v: any): string | null {
  const s = opt(v, 120);
  if (s && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(s)) throw new BadRequestException('Enter a valid email address');
  return s;
}
function pincode(v: any): string {
  const s = String(v ?? '').replace(/\s/g, '');
  if (!/^[1-9]\d{5}$/.test(s)) throw new BadRequestException('Enter a valid 6-digit PIN code');
  return s;
}
function cartLines(v: any) {
  if (!Array.isArray(v) || !v.length || v.length > 60) throw new BadRequestException('Your cart must have 1-60 titles');
  const lines = v.map((x: any) => {
    const q = x?.quantity;
    if (!Number.isInteger(q) || q < 1 || q > MAX_LINE_QTY) throw new BadRequestException(`Quantity must be 1-${MAX_LINE_QTY}`);
    return { book: uuid(x?.bookId), q };
  }).sort((a, b) => a.book.localeCompare(b.book));
  if (new Set(lines.map(l => l.book)).size !== lines.length) throw new BadRequestException('Duplicate book in cart');
  return lines;
}

// Very small per-IP limit on order creation (public endpoint).
const orderHits = new Map<string, number[]>();
function ipOf(req: any): string {
  const remote = String(req?.socket?.remoteAddress || '');
  const local = remote === '127.0.0.1' || remote === '::1' || remote === '::ffff:127.0.0.1';
  const fwd = String(req?.headers?.['x-real-ip'] || '').trim() || String(req?.headers?.['x-forwarded-for'] || '').split(',')[0].trim();
  return local && fwd ? fwd : remote || 'unknown';
}
function limitOrders(req: any) {
  if (process.env.BBT_TEST === '1') return;
  const ip = ipOf(req), now = Date.now();
  const hits = (orderHits.get(ip) || []).filter(t => now - t < 10 * 60000);
  if (hits.length >= 12) throw new HttpException('Too many orders from this network; please try again in a few minutes', 429);
  hits.push(now);
  orderHits.set(ip, hits);
  if (orderHits.size > 5000) orderHits.clear();
}

// ---------- settling a payment ----------

/** Takes stock for a paid order. Idempotent. Anything that cannot be filled becomes needs_review. */
async function settle(c: PoolClient, o: any, pay: { id: string; amount: number }) {
  if (o.razorpay_payment_id && o.razorpay_payment_id !== pay.id && o.paid_at) return; // already settled by another payment id
  // needs_review is settled only by an admin ('retry'), never again by a late webhook or poll.
  if (o.stock_taken || ['paid', 'packed', 'shipped', 'delivered', 'needs_review'].includes(o.status)) return;
  const set = (status: string, reason: string | null, taken: boolean) =>
    c.query(`UPDATE shop_orders SET status=$2, review_reason=$3, stock_taken=$4, razorpay_payment_id=$5, paid_amount_paise=$6,
      paid_at=coalesce(paid_at, now()), updated_at=now() WHERE id=$1`, [o.id, status, reason, taken, pay.id, pay.amount]);
  if (pay.amount !== num(o.total_paise)) { await set('needs_review', `Paid ${pay.amount} paise, expected ${o.total_paise}`, false); return; }
  if (o.status === 'cancelled' || o.status === 'expired') { await set('needs_review', `Payment arrived after the order was ${o.status}`, false); return; }
  const actor = await shopActor(c);
  const lines = (await c.query('SELECT book_id, quantity FROM shop_order_lines WHERE order_id=$1 ORDER BY book_id', [o.id])).rows;
  await c.query('SAVEPOINT stock');
  try {
    for (const l of lines) await move(c, actor, o.location_id, l.book_id, -l.quantity, 'online_sale', o.id);
    await c.query('RELEASE SAVEPOINT stock');
    await set('paid', null, true);
  } catch (e: any) {
    await c.query('ROLLBACK TO SAVEPOINT stock');
    await set('needs_review', e?.status === 409 ? 'Stock ran out before payment was confirmed' : String(e?.message || 'Could not take stock').slice(0, 300), false);
  }
}

/** Webhook entry point (payment.captured / order.paid). Returns false if the Razorpay order is not a shop order. */
export async function settleShopByRazorpayOrder(rzpOrderId: string, pay: { id: string; amount: number }): Promise<boolean> {
  return tx(async c => {
    const o = (await c.query('SELECT * FROM shop_orders WHERE razorpay_order_id=$1 FOR UPDATE', [rzpOrderId])).rows[0];
    if (!o) return false;
    await settle(c, o, pay);
    if (o.status !== 'needs_review' && !o.stock_taken && !o.paid_at) await onlineOrderPaid(c, o.id);
    return true;
  });
}

/** Asks Razorpay about an order still waiting for payment; captures an authorised payment; expires stale ones. */
const lastPoll = new Map<string, number>();
async function refresh(id: string, force = false) {
  const o = (await pool.query('SELECT * FROM shop_orders WHERE id=$1', [id])).rows[0];
  if (!o || o.status !== 'pending_payment') { lastPoll.delete(id); return; }
  // At most one Razorpay lookup per order every 3 s (the order page polls); the first look always runs.
  const t = Date.now();
  if (!force && t - (lastPoll.get(id) ?? 0) < 3000) return;
  lastPoll.set(id, t);
  if (lastPoll.size > 5000) for (const [k, v] of lastPoll) if (t - v > 600_000) lastPoll.delete(k);
  if (o.razorpay_order_id && razorpayEnabled()) {
    const r = await rzp('GET', `/v1/orders/${encodeURIComponent(o.razorpay_order_id)}/payments`).catch(() => null);
    const items: any[] = r?.items || [];
    let paid = items.find(p => p.status === 'captured');
    const authorised = !paid && items.find(p => p.status === 'authorized');
    if (authorised) paid = await rzp('POST', `/v1/payments/${encodeURIComponent(authorised.id)}/capture`, { amount: authorised.amount, currency: 'INR' }).catch(() => null);
    if (paid?.id && paid.status === 'captured') { await settleShopByRazorpayOrder(o.razorpay_order_id, { id: String(paid.id), amount: Number(paid.amount) }); return; }
  }
  await pool.query(`UPDATE shop_orders SET status='expired', updated_at=now() WHERE id=$1 AND status='pending_payment' AND created_at < now() - interval '${PAY_MINUTES} minutes'`, [id]);
}

async function linesOf(id: string) {
  return (await pool.query(`SELECT l.book_id, l.quantity, l.price_paise, l.title_snapshot AS title, b.cover_id, b.language
    FROM shop_order_lines l JOIN books b ON b.id=l.book_id WHERE l.order_id=$1 ORDER BY l.title_snapshot`, [id])).rows;
}

/** What the customer may see about their order. */
async function customerView(o: any) {
  return {
    orderId: o.id, orderNo: o.order_no, status: o.status, createdAt: o.created_at, paidAt: o.paid_at,
    shippedAt: o.shipped_at, deliveredAt: o.delivered_at, courier: o.courier, trackingNo: o.tracking_no,
    customerName: o.customer_name, city: o.city, pincode: o.pincode,
    subtotalPaise: num(o.subtotal_paise), shippingPaise: num(o.shipping_paise), totalPaise: num(o.total_paise),
    lines: await linesOf(o.id),
  };
}

function signatureOk(rzpOrderId: string, paymentId: string, signature: string) {
  const expected = Buffer.from(createHmac('sha256', rzpSecret()).update(`${rzpOrderId}|${paymentId}`).digest('hex'));
  const given = Buffer.from(String(signature || ''));
  return expected.length === given.length && timingSafeEqual(expected, given);
}

const STAFF_ROLES = ['super_admin', 'godown_manager'];
async function shopStaff(h: string) {
  const a = await auth(h);
  if (!STAFF_ROLES.includes(a.role)) throw new ForbiddenException();
  return a;
}

@Controller('shop')
export class ShopApi {
  // ===================== public (no sign-in) =====================

  @Get('config')
  async config() {
    return { storeName: 'BBT Tirupati Book Store', payments: razorpayEnabled(), razorpayMode: razorpayMode(), razorpayKeyId: razorpayEnabled() ? rzpKey() : null, shipping: shippingRules(), maxLineQty: MAX_LINE_QTY };
  }

  /** Languages that have at least one priced, active title. */
  @Get('languages')
  async languages() {
    return (await pool.query(`SELECT b.language, count(*)::int AS titles FROM books b WHERE b.active AND ${PRICE('b')} > 0 GROUP BY b.language ORDER BY count(*) DESC, b.language`)).rows;
  }

  /** Catalogue: ?q= &language= &sort=popular|title|price_asc|price_desc|new &inStock=1 &featured=1 &page= &pageSize= */
  @Get('books')
  async books(@Query() q: any) {
    const loc = await shopLocation();
    const where: string[] = ['price_paise > 0', '(NOT offer_item OR available > 0)']; // posters and other offer items only when really stocked online
    const args: any[] = [loc];
    if (typeof q.q === 'string' && q.q.trim()) {
      // Diacritics and hyphens are ignored on both sides, so "bhagavad gita" finds "Bhagavad-gītā".
      const folded = q.q.trim().slice(0, 80).normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase().replace(/-/g, ' ');
      args.push('%' + folded.replace(/[%_\\]/g, (m: string) => '\\' + m) + '%');
      const n = args.length;
      const fold = (col: string) => `translate(lower(${col}), 'āáàīíìūúùṛṝḷṅñṭḍṇśṣṁṃḥēō-', 'aaaiiiuuurrlnntdnssmmheo ')`;
      where.push(`(${fold('title')} LIKE $${n} OR coalesce(isbn,'') ILIKE $${n} OR sku ILIKE $${n} OR ${fold("coalesce(description,'')")} LIKE $${n})`);
    }
    if (typeof q.language === 'string' && q.language.trim()) { args.push(q.language.trim().slice(0, 60)); where.push(`language = $${args.length}`); }
    if (q.inStock === '1') where.push('available > 0');
    if (q.featured === '1') where.push('shop_featured');
    const order = ({
      title: 'title, language', price_asc: 'price_paise, title', price_desc: 'price_paise DESC, title',
    } as Record<string, string>)[q.sort] || 'shop_featured DESC, sold DESC, title';
    const size = Math.min(Math.max(Number.parseInt(q.pageSize, 10) || 24, 1), 60);
    const page = Math.max(Number.parseInt(q.page, 10) || 1, 1);
    const base = `WITH c AS (SELECT b.id, b.title, b.language, b.edition, b.isbn, b.sku, b.cover_id, b.description, b.shop_featured, b.offer_item,
        ${PRICE('b')} AS price_paise,
        coalesce((SELECT s.quantity FROM stock s WHERE s.location_id=$1 AND s.book_id=b.id),0) AS available,
        coalesce((SELECT sum(l.quantity) FROM shop_order_lines l JOIN shop_orders o ON o.id=l.order_id WHERE l.book_id=b.id AND o.stock_taken),0)
          + coalesce((SELECT sum(sl.quantity) FROM sale_lines sl WHERE sl.book_id=b.id),0) AS sold
      FROM books b WHERE b.active) `;
    const filter = `FROM c WHERE ${where.join(' AND ')}`;
    const total = (await pool.query(`${base} SELECT count(*)::int AS n ${filter}`, args)).rows[0].n;
    args.push(size, (page - 1) * size);
    const items = (await pool.query(`${base} SELECT id, title, language, edition, isbn, cover_id, shop_featured AS featured, price_paise,
        least(available, ${MAX_LINE_QTY})::int AS available ${filter}
      ORDER BY (available > 0) DESC, ${order} LIMIT $${args.length - 1} OFFSET $${args.length}`, args)).rows;
    return { items, total, page, pageSize: size };
  }

  @Get('books/:id')
  async book(@Param('id') raw: string) {
    const id = uuid(raw), loc = await shopLocation();
    const b = (await pool.query(`SELECT b.id, b.title, b.language, b.edition, b.isbn, b.sku, b.cover_id, b.description, b.shop_featured AS featured,
        ${PRICE('b')} AS price_paise, least(coalesce((SELECT s.quantity FROM stock s WHERE s.location_id=$2 AND s.book_id=b.id),0), ${MAX_LINE_QTY})::int AS available
      FROM books b WHERE b.id=$1 AND b.active`, [id, loc])).rows[0];
    if (!b || !(num(b.price_paise) > 0)) throw new NotFoundException('This book is not available online');
    // Same title in other languages, for the "also available in" row.
    const others = (await pool.query(`SELECT b.id, b.language, ${PRICE('b')} AS price_paise FROM books b
      WHERE b.active AND b.id<>$1 AND lower(b.title)=lower($2) AND ${PRICE('b')} > 0 ORDER BY b.language LIMIT 20`, [id, b.title])).rows;
    return { ...b, otherLanguages: others };
  }

  /** Cover photo of an active title (public, cacheable). */
  @Get('cover/:id')
  async cover(@Param('id') raw: string, @Res() res: any) {
    const id = uuid(raw);
    if (!(await pool.query('SELECT 1 FROM books WHERE cover_id=$1 AND active', [id])).rowCount) throw new NotFoundException('Cover missing');
    const file = join(COVER_DIR, id + '.jpg');
    if (!existsSync(file)) throw new NotFoundException('Cover missing');
    res.setHeader('Content-Type', 'image/jpeg');
    res.setHeader('Cache-Control', 'public, max-age=604800, immutable');
    res.end(readFileSync(file));
  }

  /**
   * Place an order. Body: {requestId, customer:{name, phone, email?}, address:{line1, line2?, city, state, pincode},
   * note?, lines:[{bookId, quantity}], expectedTotalPaise?}. Returns what the browser needs to open Razorpay Checkout.
   */
  @Post('orders')
  async create(@Body() b: any, @Req() req: any) {
    const requestId = uuid(b?.requestId);
    const name = str(b?.customer?.name, 80), mobile = phone(b?.customer?.phone), mail = email(b?.customer?.email);
    const line1 = str(b?.address?.line1, 160), line2 = opt(b?.address?.line2, 160), city = str(b?.address?.city, 60), state = str(b?.address?.state, 60), pin = pincode(b?.address?.pincode);
    const note = opt(b?.note, 300);
    const lines = cartLines(b?.lines);
    const again = (await pool.query('SELECT * FROM shop_orders WHERE request_id=$1', [requestId])).rows[0];
    if (again) {
      if (again.phone !== mobile) throw new ConflictException('Request ID reused');
      return { orderId: again.id, orderNo: again.order_no, status: again.status, totalPaise: num(again.total_paise), razorpayOrderId: again.razorpay_order_id, razorpayKeyId: rzpKey() };
    }
    if (!razorpayEnabled()) throw new ServiceUnavailableException('Online payment is not available right now. Please visit a BBT stall or try again later.');
    limitOrders(req);
    const loc = await shopLocation();
    const order = await tx(async c => {
      let subtotal = 0;
      const priced: { book: string; q: number; price: number; title: string }[] = [];
      for (const l of lines) {
        const r = (await c.query(`SELECT b.title, ${PRICE('b')} AS price, coalesce((SELECT s.quantity FROM stock s WHERE s.location_id=$2 AND s.book_id=b.id),0) AS have
          FROM books b WHERE b.id=$1 AND b.active`, [l.book, loc])).rows[0];
        if (!r || !(num(r.price) > 0)) throw new BadRequestException('A book in your cart is no longer sold online; please remove it');
        if (r.have < l.q) throw new ConflictException(r.have > 0 ? `Only ${r.have} copies of "${r.title}" are available` : `"${r.title}" is out of stock`);
        priced.push({ ...l, price: num(r.price), title: r.title });
        subtotal += l.q * num(r.price);
      }
      const shipping = shippingFor(subtotal), total = subtotal + shipping;
      if (b.expectedTotalPaise !== undefined && b.expectedTotalPaise !== total) throw new ConflictException(`Prices have changed; your new total is ₹${(total / 100).toFixed(2)}. Please review your cart.`);
      const id = requestId;
      const o = (await c.query(`INSERT INTO shop_orders(id,request_id,customer_name,phone,email,address_line1,address_line2,city,state,pincode,customer_note,location_id,subtotal_paise,shipping_paise,total_paise)
        VALUES($1,$1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14) RETURNING *`, [id, name, mobile, mail, line1, line2, city, state, pin, note, loc, subtotal, shipping, total])).rows[0];
      for (const p of priced) await c.query('INSERT INTO shop_order_lines VALUES($1,$2,$3,$4,$5)', [id, p.book, p.q, p.price, p.title]);
      const r = await rzp('POST', '/v1/orders', { amount: total, currency: 'INR', receipt: o.order_no, notes: { shop_order_id: id, order_no: o.order_no } });
      if (!r?.id) throw new ServiceUnavailableException('Payment gateway did not respond; please try again');
      await c.query('UPDATE shop_orders SET razorpay_order_id=$2 WHERE id=$1', [id, String(r.id)]);
      return { ...o, razorpay_order_id: String(r.id) };
    });
    return {
      orderId: order.id, orderNo: order.order_no, status: order.status, subtotalPaise: num(order.subtotal_paise), shippingPaise: num(order.shipping_paise),
      totalPaise: num(order.total_paise), razorpayOrderId: order.razorpay_order_id, razorpayKeyId: rzpKey(),
      prefill: { name, contact: mobile, email: mail || undefined },
    };
  }

  /** Razorpay Checkout handler response: {razorpayPaymentId, razorpayOrderId, razorpaySignature}. */
  @Post('orders/:id/verify')
  async verify(@Param('id') raw: string, @Body() b: any) {
    const id = uuid(raw);
    const o = (await pool.query('SELECT * FROM shop_orders WHERE id=$1', [id])).rows[0];
    if (!o) throw new NotFoundException('Unknown order');
    const paymentId = str(b?.razorpayPaymentId, 64), rzpOrderId = str(b?.razorpayOrderId, 64);
    if (rzpOrderId !== o.razorpay_order_id || !signatureOk(rzpOrderId, paymentId, b?.razorpaySignature)) throw new BadRequestException('Payment could not be verified');
    let p = await rzp('GET', `/v1/payments/${encodeURIComponent(paymentId)}`);
    if (p?.order_id && p.order_id !== rzpOrderId) throw new BadRequestException('Payment belongs to another order');
    if (p?.status === 'authorized') p = await rzp('POST', `/v1/payments/${encodeURIComponent(paymentId)}/capture`, { amount: p.amount, currency: 'INR' });
    if (p?.status === 'captured') await settleShopByRazorpayOrder(rzpOrderId, { id: paymentId, amount: Number(p.amount) });
    return customerView((await pool.query('SELECT * FROM shop_orders WHERE id=$1', [id])).rows[0]);
  }

  /** Poll after checkout (by order id from the same browser). */
  @Get('orders/:id/status')
  async status(@Param('id') raw: string) {
    const id = uuid(raw);
    await refresh(id);
    const o = (await pool.query('SELECT * FROM shop_orders WHERE id=$1', [id])).rows[0];
    if (!o) throw new NotFoundException('Unknown order');
    return customerView(o);
  }

  /** Track an order: ?orderNo=BBT1001&phone=98xxxxxxxx */
  @Get('track')
  async track(@Query('orderNo') no: string, @Query('phone') ph: string) {
    const orderNo = String(no ?? '').trim().toUpperCase().replace(/\s/g, '');
    const mobile = phone(ph);
    const o = (await pool.query('SELECT * FROM shop_orders WHERE order_no=$1 AND phone=$2', [orderNo, mobile])).rows[0];
    if (!o) throw new NotFoundException('No order found with that number and mobile');
    await refresh(o.id);
    return customerView((await pool.query('SELECT * FROM shop_orders WHERE id=$1', [o.id])).rows[0]);
  }

  // ===================== staff (admin / godown keeper) =====================

  /** Orders to handle. ?status=paid|packed|shipped|delivered|needs_review|pending_payment|cancelled|expired|refund_due|open &q= */
  @Get('admin/orders')
  async list(@Headers('authorization') h: string, @Query() q: any) {
    await shopStaff(h);
    await pool.query(`UPDATE shop_orders SET status='expired', updated_at=now() WHERE status='pending_payment' AND created_at < now() - interval '${PAY_MINUTES * 24} minutes'`);
    const where: string[] = [], args: any[] = [];
    const s = String(q.status || 'open');
    if (s === 'open') where.push("o.status IN ('paid','packed','needs_review')");
    else if (s === 'refund_due') where.push('o.refund_due');
    else if (s !== 'all') { args.push(s); where.push(`o.status=$${args.length}`); }
    if (typeof q.q === 'string' && q.q.trim()) {
      args.push('%' + q.q.trim().slice(0, 60) + '%');
      where.push(`(o.order_no ILIKE $${args.length} OR o.phone ILIKE $${args.length} OR o.customer_name ILIKE $${args.length})`);
    }
    return (await pool.query(`SELECT o.id, o.order_no, o.status, o.customer_name, o.phone, o.city, o.pincode, o.total_paise, o.refund_due, o.review_reason,
        o.created_at, o.paid_at, o.courier, o.tracking_no, (SELECT sum(quantity)::int FROM shop_order_lines WHERE order_id=o.id) AS items
      FROM shop_orders o ${where.length ? 'WHERE ' + where.join(' AND ') : ''} ORDER BY o.created_at DESC LIMIT 300`, args)).rows;
  }

  @Get('admin/summary')
  async summary(@Headers('authorization') h: string) {
    await shopStaff(h);
    const r = (await pool.query(`SELECT
        count(*) FILTER (WHERE status='paid')::int AS to_pack,
        count(*) FILTER (WHERE status='packed')::int AS to_ship,
        count(*) FILTER (WHERE status='shipped')::int AS in_transit,
        count(*) FILTER (WHERE status='needs_review')::int AS needs_review,
        count(*) FILTER (WHERE refund_due)::int AS refund_due,
        coalesce(sum(total_paise) FILTER (WHERE stock_taken AND (paid_at AT TIME ZONE 'Asia/Kolkata')::date = ${IST_TODAY}),0)::bigint AS today_paise,
        count(*) FILTER (WHERE stock_taken AND (paid_at AT TIME ZONE 'Asia/Kolkata')::date = ${IST_TODAY})::int AS today_orders,
        coalesce(sum(total_paise) FILTER (WHERE stock_taken AND paid_at >= date_trunc('month', now() AT TIME ZONE 'Asia/Kolkata') AT TIME ZONE 'Asia/Kolkata'),0)::bigint AS month_paise
      FROM shop_orders`)).rows[0];
    return { ...r, today_paise: num(r.today_paise), month_paise: num(r.month_paise), payments: razorpayMode(), locationId: await shopLocation().catch(() => null) };
  }

  @Get('admin/orders/:id')
  async detail(@Headers('authorization') h: string, @Param('id') raw: string) {
    await shopStaff(h);
    const id = uuid(raw);
    await refresh(id);
    const o = (await pool.query(`SELECT o.*, l.name AS location_name, s.username AS updated_by_name FROM shop_orders o
      JOIN locations l ON l.id=o.location_id LEFT JOIN staff s ON s.id=o.updated_by WHERE o.id=$1`, [id])).rows[0];
    if (!o) throw new NotFoundException('Unknown order');
    return { ...o, subtotal_paise: num(o.subtotal_paise), shipping_paise: num(o.shipping_paise), total_paise: num(o.total_paise), paid_amount_paise: o.paid_amount_paise == null ? null : num(o.paid_amount_paise), lines: await linesOf(id) };
  }

  /**
   * Move an order along: {requestId, orderId, action: pack|ship|deliver|cancel|retry|refunded|note, courier?, trackingNo?, note?}.
   * cancel / retry / refunded are admin only. Cancelling an order whose stock was taken puts the books back.
   */
  @Post('admin/orders/action')
  async action(@Headers('authorization') h: string, @Body() b: any) {
    const a = await shopStaff(h);
    const id = uuid(b?.orderId), act = String(b?.action || '');
    if (!['pack', 'ship', 'deliver', 'cancel', 'retry', 'refunded', 'note'].includes(act)) throw new BadRequestException('Unknown action');
    if (['cancel', 'retry', 'refunded'].includes(act)) admin(a);
    const note = opt(b?.note, 500);
    return operation(a, b, 'shopOrderAction', async c => {
      const o = (await c.query('SELECT * FROM shop_orders WHERE id=$1 FOR UPDATE', [id])).rows[0];
      if (!o) throw new NotFoundException('Unknown order');
      const need = (...st: string[]) => { if (!st.includes(o.status)) throw new ConflictException(`Order is ${o.status.replace('_', ' ')}`); };
      // `sql` is the action's own column changes (or '' for none); updated_by/updated_at/admin_note are always set here once.
      const upd = (sql: string, args: any[] = []) => c.query(`UPDATE shop_orders SET ${sql ? sql + ', ' : ''}updated_by=$2, updated_at=now()${note ? ', admin_note=$3' : ''} WHERE id=$1`, [id, a.id, ...(note ? [note] : []), ...args]);
      const p = note ? 4 : 3; // index of the first extra arg
      if (act === 'pack') { need('paid'); await upd("status='packed'"); }
      else if (act === 'ship') {
        need('paid', 'packed');
        const courier = str(b?.courier, 60), tracking = str(b?.trackingNo, 80);
        await upd(`status='shipped', shipped_at=now(), courier=$${p}, tracking_no=$${p + 1}`, [courier, tracking]);
      } else if (act === 'deliver') { need('shipped'); await upd("status='delivered', delivered_at=now()"); }
      else if (act === 'cancel') {
        need('pending_payment', 'paid', 'packed', 'needs_review', 'expired');
        if (o.stock_taken) {
          const lines = (await c.query('SELECT book_id, quantity FROM shop_order_lines WHERE order_id=$1 ORDER BY book_id', [id])).rows;
          for (const l of lines) await move(c, a, o.location_id, l.book_id, l.quantity, 'online_cancel', id);
        }
        await upd(`status='cancelled', cancelled_at=now(), stock_taken=false, refund_due=(paid_at IS NOT NULL)`);
      } else if (act === 'retry') {
        need('needs_review');
        if (!o.razorpay_payment_id || num(o.paid_amount_paise) !== num(o.total_paise)) throw new ConflictException('Payment does not match the order; refund it in Razorpay and cancel');
        await c.query("UPDATE shop_orders SET status='pending_payment' WHERE id=$1", [id]);
        await settle(c, { ...o, status: 'pending_payment', paid_at: null }, { id: o.razorpay_payment_id, amount: num(o.paid_amount_paise) });
        const now = (await c.query('SELECT status, review_reason FROM shop_orders WHERE id=$1', [id])).rows[0];
        if (now.status !== 'paid') throw new ConflictException(now.review_reason || 'Still cannot fill this order');
        await upd('');
      } else if (act === 'refunded') { if (!o.refund_due) throw new ConflictException('No refund is due'); await upd('refund_due=false'); }
      else { if (!note) throw new BadRequestException('Write a note'); await upd(''); }
      const r = (await c.query('SELECT id, order_no, status, refund_due, courier, tracking_no FROM shop_orders WHERE id=$1', [id])).rows[0];
      return { ...r };
    });
  }

  /** Admin: show a title on the home page and/or give it a description. {requestId, bookId, featured?, description?} */
  @Post('admin/books')
  async bookSettings(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    admin(a);
    const bookId = uuid(b?.bookId);
    if (b.featured !== undefined && typeof b.featured !== 'boolean') throw new BadRequestException('featured must be true or false');
    if (b.description !== undefined && b.description !== null && (typeof b.description !== 'string' || b.description.length > 4000)) throw new BadRequestException('Description is too long');
    return operation(a, b, 'shopBook', async c => {
      const r = (await c.query(`UPDATE books SET shop_featured=coalesce($2, shop_featured),
          description=CASE WHEN $3::boolean THEN $4 ELSE description END WHERE id=$1 RETURNING id, shop_featured AS featured, description`,
        [bookId, b.featured ?? null, b.description !== undefined, typeof b.description === 'string' ? b.description.trim() || null : null])).rows[0];
      if (!r) throw new NotFoundException('Unknown book');
      return r;
    });
  }
}
