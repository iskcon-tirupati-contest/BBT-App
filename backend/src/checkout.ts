// Checkout: the shared sale writer, barcode lookup/linking and Razorpay dynamic UPI QR payments.
//
// Razorpay flow: start() validates the cart and asks Razorpay for a single-use QR for the exact amount.
// The sale is written only when Razorpay reports a captured payment, either through the signed webhook
// or when the app polls (the server asks Razorpay directly), so a seller can never mark UPI paid by hand.
// Anything that cannot be turned into a sale (amount mismatch, stock gone, shift closed) becomes
// 'needs_review' for an admin instead of being lost.
import { Body, Controller, Get, Post, Headers, Param, Query, Req, BadRequestException, ConflictException, ForbiddenException, NotFoundException, ServiceUnavailableException, UnauthorizedException } from '@nestjs/common';
import type { RawBodyRequest } from '@nestjs/common';
import { createHmac, timingSafeEqual } from 'node:crypto';
import { PNG } from 'pngjs';
import jsQR from 'jsqr';
import { pool, uuid, qty, auth, admin, access, location, move, operation, tx, num } from './core';
import type { Actor, PoolClient } from './core';
import { settleShopByRazorpayOrder } from './shop';
import { saleMade } from './notifications';

/** max = the customer pays the title's maximum price; the extra goes to free offers and donation. */
export type SaleLine = { book: string; q: number; max?: boolean };
export type OfferLine = { book: string; q: number };

/** Validates [{bookId, quantity}] (max 100), sorted by book so row locks are taken in a stable order. */
export function parseSaleLines(v: any): SaleLine[] {
  if (!Array.isArray(v) || !v.length || v.length > 100) throw new BadRequestException('lines must have 1-100 entries');
  const lines = v.map((x: any) => {
    if (x?.priceChoice !== undefined && !['min', 'max'].includes(x.priceChoice)) throw new BadRequestException('priceChoice must be min or max');
    return { book: uuid(x?.bookId), q: qty(x?.quantity), ...(x?.priceChoice === 'max' ? { max: true } : {}) } as SaleLine;
  }).sort((x, y) => x.book.localeCompare(y.book));
  if (new Set(lines.map(l => l.book)).size !== lines.length) throw new BadRequestException('Duplicate book');
  return lines;
}

/** Free offer items [{bookId, quantity}] (max 50, may be empty). */
export function parseOffers(v: any): OfferLine[] {
  if (v === undefined || v === null) return [];
  if (!Array.isArray(v) || v.length > 50) throw new BadRequestException('offers must have 0-50 entries');
  const lines = v.map((x: any) => ({ book: uuid(x?.bookId), q: qty(x?.quantity) })).sort((x, y) => x.book.localeCompare(y.book));
  if (new Set(lines.map(l => l.book)).size !== lines.length) throw new BadRequestException('Duplicate offer item');
  return lines;
}

/** Optional customerName and customerPhone (Indian mobile, stored as 10 digits). */
export function parseCustomer(b: any): { name: string | null; phone: string | null } {
  const name = typeof b?.customerName === 'string' ? b.customerName.trim().slice(0, 100) : '';
  const digits = b?.customerPhone === undefined || b?.customerPhone === null ? '' : String(b.customerPhone).replace(/\D/g, '');
  const phone = digits.length === 12 && digits.startsWith('91') ? digits.slice(2) : digits;
  if (phone && !/^[6-9]\d{9}$/.test(phone)) throw new BadRequestException('Mobile number must be 10 digits');
  return { name: name || null, phone: phone || null };
}

const PRICE_AT = `SELECT b.title, b.max_price_paise, COALESCE((SELECT p.price_paise FROM product_prices p JOIN price_lists pl ON pl.id=p.price_list_id
  WHERE p.book_id=b.id AND pl.name='STANDARD' AND pl.active AND p.effective_from<=$2 ORDER BY p.effective_from DESC LIMIT 1), b.price_paise) AS price_paise
  FROM books b WHERE b.id=$1 AND b.active`;

/** IST calendar date for live selling prices (same clock the stock/cart UI uses). */
function istToday(): string {
  return new Date().toLocaleDateString('en-CA', { timeZone: 'Asia/Kolkata' });
}

/**
 * Selling price for a book. Uses IST "today", not shift.business_date — overnight open shifts
 * would otherwise keep yesterday's price until the shift is closed (cart showed new, EMI charged old).
 */
async function priced(c: PoolClient, book: string, _asOfDate?: any): Promise<{ title: string; price: number; max: number | null }> {
  const r = (await c.query(PRICE_AT, [book, istToday()])).rows[0];
  if (!r) throw new BadRequestException('Invalid book');
  if (!Number.isSafeInteger(r.price_paise) || r.price_paise <= 0) throw new BadRequestException('Selling price not configured for ' + r.title);
  return { title: r.title, price: r.price_paise, max: r.max_price_paise > r.price_paise ? r.max_price_paise : null };
}

type Quote = {
  items: { book: string; q: number; title: string; base: number; price: number }[];
  offers: { book: string; q: number; title: string; price: number }[];
  gross: number; pool: number; offerValue: number;
};

/**
 * Prices a cart. pool is the extra paid by choosing maximum prices; offers (free items, at their normal price) must fit
 * inside it. checkPool is off only when settling a Razorpay payment, where it was already checked before the QR.
 */
async function quoteCart(c: PoolClient, lines: SaleLine[], offers: OfferLine[], asOf: any, checkPool = true): Promise<Quote> {
  const r: Quote = { items: [], offers: [], gross: 0, pool: 0, offerValue: 0 };
  for (const x of lines) {
    const b = await priced(c, x.book, asOf);
    if (x.max && b.max === null) throw new ConflictException(`Maximum price of ${b.title} was changed; refresh and try again`);
    const price = x.max ? b.max! : b.price;
    r.items.push({ book: x.book, q: x.q, title: b.title, base: b.price, price });
    r.gross += x.q * price;
    r.pool += x.q * (price - b.price);
  }
  for (const x of offers) {
    const b = await priced(c, x.book, asOf);
    r.offers.push({ book: x.book, q: x.q, title: b.title, price: b.price });
    r.offerValue += x.q * b.price;
  }
  if (!Number.isSafeInteger(r.gross) || r.gross <= 0 || r.gross > 2147483647) throw new BadRequestException('Invalid sale total');
  if (checkPool && r.offerValue > r.pool) throw new BadRequestException(`Offers are worth ₹${(r.offerValue / 100).toFixed(2)} but only ₹${(r.pool / 100).toFixed(2)} is available`);
  return r;
}

/** Stall stock must cover what is sold and given free (the same title can be both). Used before showing a Razorpay QR. */
async function assertInStock(c: PoolClient, locationId: string, quote: Quote) {
  const need = new Map<string, { q: number; title: string }>();
  for (const x of [...quote.items, ...quote.offers]) need.set(x.book, { q: (need.get(x.book)?.q ?? 0) + x.q, title: x.title });
  for (const [book, n] of need) {
    const have = (await c.query('SELECT quantity FROM stock WHERE location_id=$1 AND book_id=$2', [locationId, book])).rows[0]?.quantity ?? 0;
    if (have < n.q) throw new ConflictException(`Only ${have} in stock: ${n.title}`);
  }
}

/**
 * Locks the open shift and checks the seller is a member who is still on duty at [soldAt].
 * null = the customer has already paid (Razorpay): that sale is always recorded.
 */
async function openShiftFor(c: PoolClient, sellerId: string, locationId: string, shiftId: string, soldAt: Date | null = new Date()) {
  await location(c, locationId, 'stall');
  const shift = (await c.query('SELECT * FROM shifts WHERE id=$1 AND location_id=$2 FOR UPDATE', [shiftId, locationId])).rows[0];
  if (!shift || shift.status !== 'open') throw new ConflictException('Open shift required');
  if (!(await c.query('SELECT 1 FROM shift_members WHERE shift_id=$1 AND staff_id=$2', [shiftId, sellerId])).rowCount) throw new ForbiddenException('Not a shift member');
  // Once anyone on this shift uses Open Shift, every seller must have opened it themselves before selling.
  if ((await c.query('SELECT 1 FROM shift_attendance WHERE shift_id=$1 HAVING bool_and(staff_id<>$2)', [shiftId, sellerId])).rowCount) throw new ForbiddenException('Open your shift (photo at the stall) before selling');
  // The stall stays open for the others, but who closed their own shift cannot sell any more.
  if (soldAt && (await c.query('SELECT 1 FROM shift_attendance WHERE shift_id=$1 AND staff_id=$2 AND checkout_at<$3', [shiftId, sellerId, soldAt])).rowCount)
    throw new ForbiddenException('You have closed your shift, so you cannot sell any more today');
  return shift;
}

/**
 * Writes a sale, its lines, stock movements and the payment. Caller has already checked the actor may sell
 * at this stall. expectedTotal (Razorpay) aborts the sale if prices changed after the QR was shown.
 */
export type PayMethod = 'cash' | 'upi' | 'mixed' | 'emi';

/** EMI is hidden for now; EMI_ENABLED=true brings it back in the app without an update. */
export const emiEnabled = () => process.env.EMI_ENABLED === 'true';

/** Minimum cart total (paise) for bank/card EMI via Payment Link. Override with EMI_MIN_PAISE. */
export function emiMinPaise(): number {
  const v = Number(process.env.EMI_MIN_PAISE);
  return Number.isSafeInteger(v) && v >= 0 ? v : 300000; // ₹3,000
}

/**
 * Body fields for a sale's payment: paymentMethod cash | upi | mixed; qrCodeId for stall-QR UPI; cashPaise for the
 * cash part of a mixed sale (the rest is UPI). Throws on inconsistent combinations.
 */
export function parsePayment(b: any, requireQr: boolean): { method: PayMethod; qr: string | null; cashPaise: number } {
  const method = b?.paymentMethod;
  if (!['cash', 'upi', 'mixed'].includes(method)) throw new BadRequestException('paymentMethod must be cash, upi or mixed');
  if (method === 'cash' && b.qrCodeId) throw new BadRequestException('Cash cannot use QR');
  const qr = method === 'cash' ? null : requireQr ? uuid(b.qrCodeId) : b.qrCodeId ? uuid(b.qrCodeId) : null;
  let cashPaise = 0;
  if (method === 'mixed') {
    if (!Number.isSafeInteger(b.cashPaise) || b.cashPaise <= 0) throw new BadRequestException('cashPaise must be a positive amount for mixed payment');
    cashPaise = b.cashPaise;
  } else if (b.cashPaise !== undefined && b.cashPaise !== null && b.cashPaise !== 0) throw new BadRequestException('cashPaise is only for mixed payment');
  return { method, qr, cashPaise };
}

/**
 * Largest discount a role may give, as % of the cart's list total. Seller 10, stall manager 25, admin 50
 * by default; override with DISCOUNT_MAX_PCT_SELLER / _MANAGER / _ADMIN.
 */
export function discountMaxPct(role: string): number {
  const env = (k: string, d: number) => { const v = Number(process.env[k]); return Number.isFinite(v) && v >= 0 && v <= 100 ? v : d; };
  if (role === 'super_admin') return env('DISCOUNT_MAX_PCT_ADMIN', 50);
  if (role === 'stall_manager') return env('DISCOUNT_MAX_PCT_MANAGER', 25);
  if (role === 'seller') return env('DISCOUNT_MAX_PCT_SELLER', 10);
  return 0;
}

/** Body fields discountPaise (whole sale, paise) and optional discountReason. */
export function parseDiscount(b: any): { discountPaise: number; discountReason: string | null } {
  const d = b?.discountPaise === undefined || b?.discountPaise === null ? 0 : b.discountPaise;
  if (!Number.isSafeInteger(d) || d < 0) throw new BadRequestException('discountPaise must be a whole amount in paise, 0 or more');
  if (d === 0) return { discountPaise: 0, discountReason: null };
  const reason = typeof b.discountReason === 'string' ? b.discountReason.trim().slice(0, 200) : '';
  return { discountPaise: d, discountReason: reason || null };
}

/** Checks a discount against the role limit and returns the amount payable (list total - discount). */
export function applyDiscount(gross: number, discount: number, maxPct: number): number {
  if (discount <= 0) return gross;
  const limit = Math.floor((gross * maxPct) / 100);
  if (discount > limit) throw new ForbiddenException(`Discount is more than your limit of ${maxPct}% (₹${(limit / 100).toFixed(2)} on this sale)`);
  if (discount >= gross) throw new BadRequestException('Discount must be less than the total');
  return gross - discount;
}

/** Offline sales send when the phone rang them; accepted within the last 3 days (1 hour of phone clock drift allowed). */
export function parseClientTime(v: any): Date | null {
  if (v === undefined || v === null || v === '') return null;
  const t = new Date(String(v));
  const ms = t.getTime();
  if (!Number.isFinite(ms) || ms > Date.now() + 3600000 || ms < Date.now() - 3 * 86400000) throw new BadRequestException('Invalid clientCreatedAt (check the phone date and time)');
  return t;
}

export async function insertSale(c: PoolClient, a: Actor, p: {
  id: string; locationId: string; shiftId: string; method: PayMethod; lines: SaleLine[];
  qrCodeId?: string | null; razorpayPaymentId?: string | null; expectedTotal?: number; cashPaise?: number; clientCreatedAt?: Date | null;
  /** Whole-sale discount; discountMaxPct is the seller's limit (Razorpay settle passes 100: checked at QR start). */
  discountPaise?: number; discountReason?: string | null; discountMaxPct?: number;
  /** Free items paid from the maximum-price extra, and the customer's optional name and mobile. */
  offers?: OfferLine[]; offersChecked?: boolean; customer?: { name: string | null; phone: string | null };
}): Promise<number> {
  // A sale made before the seller closed and sent later (no network) still counts; two minutes for a phone clock that is ahead.
  const soldAt = p.clientCreatedAt ? new Date(p.clientCreatedAt.getTime() - 120000) : new Date();
  const shift = await openShiftFor(c, a.id, p.locationId, p.shiftId, p.razorpayPaymentId ? null : soldAt);
  if (p.qrCodeId && !(await c.query("SELECT 1 FROM payment_qr_codes WHERE id=$1 AND location_id=$2 AND purpose='books' AND active_from<=now() AND (active_until IS NULL OR active_until>now())", [p.qrCodeId, p.locationId])).rowCount)
    throw new BadRequestException('Invalid stall QR');
  const discount = p.discountPaise ?? 0;
  const quote = await quoteCart(c, p.lines, p.offers ?? [], shift.business_date, !p.offersChecked);
  const total = applyDiscount(quote.gross, discount, p.discountMaxPct ?? 0);
  // Extra money the customer really left with us: what is over after free items and any discount.
  const donation = Math.max(0, quote.pool - quote.offerValue - discount);
  await c.query(`INSERT INTO sales(id,location_id,seller_id,payment_method,shift_id,client_created_at,discount_paise,discount_reason,
      offer_pool_paise,offer_value_paise,donation_paise,customer_name,customer_phone) VALUES($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13)`,
    [p.id, p.locationId, a.id, p.method, p.shiftId, p.clientCreatedAt ?? null, discount, discount > 0 ? p.discountReason ?? null : null,
      quote.pool, quote.offerValue, donation, p.customer?.name ?? null, p.customer?.phone ?? null]);
  for (const x of quote.items) {
    await move(c, a, p.locationId, x.book, -x.q, 'sale', p.id);
    await c.query('INSERT INTO sale_lines(sale_id,book_id,quantity,price_paise,title_snapshot,base_price_paise) VALUES($1,$2,$3,$4,$5,$6)', [p.id, x.book, x.q, x.price, x.title, x.base]);
  }
  for (const x of quote.offers) {
    await move(c, a, p.locationId, x.book, -x.q, 'sale', p.id);
    await c.query('INSERT INTO sale_offer_lines(sale_id,book_id,quantity,price_paise,title_snapshot) VALUES($1,$2,$3,$4,$5)', [p.id, x.book, x.q, x.price, x.title]);
  }
  if (p.expectedTotal !== undefined && total !== p.expectedTotal) throw new ConflictException(`Price changed: paid ${p.expectedTotal}, cart now ${total} paise`);
  const pay = 'INSERT INTO sale_payments(sale_id,method,amount_paise,qr_code_id,razorpay_payment_id) VALUES($1,$2,$3,$4,$5)';
  if (p.method === 'mixed') {
    const cash = p.cashPaise ?? 0;
    if (cash <= 0 || cash >= total) throw new BadRequestException(`Cash part must be between ₹0 and the total ₹${(total / 100).toFixed(2)}`);
    if (!p.qrCodeId && !p.razorpayPaymentId) throw new BadRequestException('Mixed payment needs the UPI part (stall QR or Razorpay)');
    await c.query(pay, [p.id, 'cash', cash, null, null]);
    await c.query(pay, [p.id, 'upi', total - cash, p.qrCodeId ?? null, p.razorpayPaymentId ?? null]);
  } else {
    await c.query(pay, [p.id, p.method, total, p.qrCodeId ?? null, p.razorpayPaymentId ?? null]);
  }
  await saleMade(c, a.id, p.id);
  return total;
}

// ---------- barcodes ----------

export function normalizeCode(v: any): string {
  const s = String(v ?? '').toUpperCase().replace(/[^0-9A-Z]/g, '');
  if (s.length < 4 || s.length > 64) throw new BadRequestException('Invalid barcode');
  return s;
}

/** A printed EAN-13 (978…) and the ISBN-10 stored in the catalogue are the same book: try both forms. */
export function barcodeCandidates(code: string): string[] {
  const out = [code];
  if (/^97[89]\d{10}$/.test(code) && code.startsWith('978')) {
    const core = code.slice(3, 12);
    const sum = [...core].reduce((s, d, i) => s + Number(d) * (10 - i), 0);
    const check = (11 - (sum % 11)) % 11;
    out.push(core + (check === 10 ? 'X' : String(check)));
  } else if (/^\d{9}[\dX]$/.test(code)) {
    const core = '978' + code.slice(0, 9);
    const sum = [...core].reduce((s, d, i) => s + Number(d) * (i % 2 ? 3 : 1), 0);
    out.push(core + String((10 - (sum % 10)) % 10));
  }
  return out;
}

/** Books matching any candidate code: linked barcodes, or the catalogue ISBN itself (books added after seeding). */
export const BOOK_BY_CODE = `SELECT * FROM (
  SELECT bc.code, b.id AS book_id, b.title, b.language, b.sku FROM book_barcodes bc JOIN books b ON b.id=bc.book_id WHERE bc.code = ANY($1::text[]) AND b.active
  UNION
  SELECT upper(regexp_replace(b.isbn,'[^0-9A-Za-z]','','g')), b.id, b.title, b.language, b.sku FROM books b
   WHERE b.isbn IS NOT NULL AND upper(regexp_replace(b.isbn,'[^0-9A-Za-z]','','g')) = ANY($1::text[]) AND b.active) m`;

// ---------- Razorpay ----------

const ORDER_MINUTES = 15;
export const rzpKey = () => process.env.RAZORPAY_KEY_ID || '';
export const rzpSecret = () => process.env.RAZORPAY_KEY_SECRET || '';
/**
 * Go-live guard: on a production server (NODE_ENV=production) test keys are switched off unless
 * RAZORPAY_ALLOW_TEST=true, so real customers are never shown a test-mode QR they cannot pay.
 */
export const razorpayMode = (): 'live' | 'test' | 'off' => {
  if (!rzpKey() || !rzpSecret()) return 'off';
  const test = rzpKey().startsWith('rzp_test_');
  if (test && process.env.NODE_ENV === 'production' && process.env.RAZORPAY_ALLOW_TEST !== 'true') return 'off';
  return test ? 'test' : 'live';
};
export const razorpayEnabled = () => razorpayMode() !== 'off';

export async function rzp(method: 'GET' | 'POST', path: string, body?: any): Promise<any> {
  if (!razorpayEnabled()) throw new ServiceUnavailableException('Razorpay is not configured');
  let res: Response;
  try {
    res = await fetch((process.env.RAZORPAY_API_URL || 'https://api.razorpay.com') + path, {
      method,
      headers: { authorization: 'Basic ' + Buffer.from(`${rzpKey()}:${rzpSecret()}`).toString('base64'), 'content-type': 'application/json' },
      body: body ? JSON.stringify(body) : undefined,
      signal: AbortSignal.timeout(10000),
    });
  } catch {
    throw new ServiceUnavailableException('Razorpay unreachable; check internet and retry');
  }
  const json: any = await res.json().catch(() => ({}));
  if (!res.ok) throw new ServiceUnavailableException('Razorpay: ' + (json?.error?.description || `HTTP ${res.status}`));
  return json;
}

type Payment = { id: string; amount: number };

/** Turns a captured Razorpay payment into the sale. Idempotent: a settled order is returned unchanged. */
export async function settleOrder(orderId: string, pay: Payment) {
  return tx(async c => {
    const o = (await c.query('SELECT * FROM razorpay_orders WHERE id=$1 FOR UPDATE', [orderId])).rows[0];
    if (!o || o.razorpay_payment_id) return o ?? null;
    const review = async (reason: string) => {
      await c.query("UPDATE razorpay_orders SET status='needs_review', review_reason=$2, razorpay_payment_id=$3, paid_amount_paise=$4, updated_at=now() WHERE id=$1", [orderId, reason, pay.id, pay.amount]);
    };
    if (pay.amount !== num(o.amount_paise)) { await review(`Paid ${pay.amount} paise, expected ${o.amount_paise}`); return o; }
    await c.query('SAVEPOINT sale');
    try {
      const lines: SaleLine[] = o.lines.map((l: any) => ({ book: l.book, q: l.q, max: !!l.max }));
      const cash = num(o.cash_paise);
      const method: PayMethod = cash > 0 ? 'mixed' : o.channel === 'emi_link' ? 'emi' : 'upi';
      await insertSale(c, { id: o.seller_id, role: 'seller' }, {
        id: o.id, locationId: o.location_id, shiftId: o.shift_id, method, lines,
        razorpayPaymentId: pay.id, expectedTotal: pay.amount + cash, cashPaise: cash,
        discountPaise: num(o.discount_paise), discountReason: o.discount_reason, discountMaxPct: 100,
        offers: o.offers ?? [], offersChecked: true, customer: { name: o.customer_name, phone: o.customer_phone },
      });
      await c.query('RELEASE SAVEPOINT sale');
      await c.query("UPDATE razorpay_orders SET status='paid', sale_id=id, razorpay_payment_id=$2, paid_amount_paise=$3, updated_at=now() WHERE id=$1", [orderId, pay.id, pay.amount]);
    } catch (e: any) {
      await c.query('ROLLBACK TO SAVEPOINT sale');
      await review(String(e?.message || 'Sale could not be recorded').slice(0, 500));
    }
    return o;
  });
}

/** Asks Razorpay whether the QR / Payment Link was paid; settles or expires the order. Throttled to one check per 3 s. */
async function refreshOrder(orderId: string) {
  const o = (await pool.query('SELECT * FROM razorpay_orders WHERE id=$1', [orderId])).rows[0];
  if (!o || o.status !== 'pending') return;
  if (o.checked_at && Date.now() - new Date(o.checked_at).getTime() < 3000) return;
  await pool.query('UPDATE razorpay_orders SET checked_at=now() WHERE id=$1', [orderId]);
  if (o.channel === 'emi_link' && o.payment_link_id) {
    const link = await rzp('GET', `/v1/payment_links/${encodeURIComponent(o.payment_link_id)}`);
    const paid = (link?.payments || []).find((p: any) => p.status === 'captured')
      || (link?.status === 'paid' && link?.payments?.[0]);
    if (paid?.payment_id || paid?.id) {
      await settleOrder(orderId, {
        id: String(paid.payment_id || paid.id),
        amount: Number(paid.amount ?? o.amount_paise),
      });
      return;
    }
  } else if (o.qr_id) {
    const r = await rzp('GET', `/v1/payments/qr_codes/${encodeURIComponent(o.qr_id)}/payments`);
    const paid = (r?.items || []).find((p: any) => p.status === 'captured');
    if (paid) { await settleOrder(orderId, { id: String(paid.id), amount: Number(paid.amount) }); return; }
  }
  await pool.query("UPDATE razorpay_orders SET status='expired', updated_at=now() WHERE id=$1 AND status='pending' AND expires_at<now()", [orderId]);
}

async function orderFor(a: Actor, orderId: string) {
  const o = (await pool.query('SELECT * FROM razorpay_orders WHERE id=$1', [orderId])).rows[0];
  if (!o) throw new NotFoundException('Unknown payment');
  if (a.role !== 'super_admin' && o.seller_id !== a.id) {
    const mgr = a.role === 'stall_manager' && (await pool.query('SELECT 1 FROM staff_locations WHERE staff_id=$1 AND location_id=$2', [a.id, o.location_id])).rowCount;
    if (!mgr) throw new ForbiddenException();
  }
  return o;
}

const view = (o: any) => ({
  orderId: o.id, status: o.status, channel: o.channel || 'upi_qr', amountPaise: num(o.amount_paise), cashPaise: num(o.cash_paise),
  qrImageUrl: o.qr_image_url, paymentLinkUrl: o.payment_link_url, expiresAt: o.expires_at,
  saleId: o.sale_id, paymentId: o.razorpay_payment_id, reviewReason: o.review_reason,
});

/** Prefer Razorpay's image_content; otherwise download the branded PNG and decode the UPI string (so the phone can draw a local QR instantly). */
async function qrPayloadFrom(qr: any): Promise<string | null> {
  const direct = typeof qr?.image_content === 'string' ? qr.image_content.trim() : '';
  if (direct.startsWith('upi://')) return direct;
  const url = typeof qr?.image_url === 'string' ? qr.image_url.trim() : '';
  if (!url) return null;
  try {
    const res = await fetch(url, { signal: AbortSignal.timeout(8000) });
    if (!res.ok) return null;
    const buf = Buffer.from(await res.arrayBuffer());
    if (buf.length < 100 || buf[0] !== 0x89) return null; // PNG only
    const png = PNG.sync.read(buf);
    const code = jsQR(new Uint8ClampedArray(png.data.buffer, png.data.byteOffset, png.data.byteLength), png.width, png.height);
    const data = code?.data?.trim() || '';
    return data.startsWith('upi://') ? data : null;
  } catch {
    return null;
  }
}

function verifySignature(raw: Buffer | undefined, signature: string | undefined): boolean {
  const secret = process.env.RAZORPAY_WEBHOOK_SECRET;
  if (!secret || !raw || !signature) return false;
  const expected = Buffer.from(createHmac('sha256', secret).update(raw).digest('hex'));
  const given = Buffer.from(String(signature));
  return expected.length === given.length && timingSafeEqual(expected, given);
}

@Controller()
export class CheckoutApi {
  @Get('payments/config')
  async config(@Headers('authorization') h: string) {
    const a = await auth(h);
    return {
      razorpay: razorpayEnabled(), razorpayMode: razorpayMode(), orderMinutes: ORDER_MINUTES,
      discountMaxPct: discountMaxPct(a.role), emi: razorpayEnabled() && emiEnabled(), emiMinPaise: emiMinPaise(),
    };
  }

  /** Find the book for a scanned barcode (EAN-13/ISBN-10 aware). */
  @Get('barcodes/:code')
  async lookup(@Headers('authorization') h: string, @Param('code') raw: string) {
    await auth(h);
    const r = (await pool.query(BOOK_BY_CODE + ' LIMIT 1', [barcodeCandidates(normalizeCode(raw))])).rows[0];
    if (!r) throw new NotFoundException('Unknown barcode');
    return r;
  }

  /**
   * Link a barcode to a book. Stall managers, godown keepers and admins can link any title. A seller who scans an
   * unknown book while selling can link it too, but only to a title of the open stall that has no barcode yet.
   * move: the code was on the wrong title (e.g. a duplicate in the catalogue); admin and godown keeper only.
   */
  @Post('barcodes')
  async link(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    if (!['super_admin', 'stall_manager', 'godown_manager', 'seller'].includes(a.role)) throw new ForbiddenException();
    const code = normalizeCode(b.code), book = uuid(b.bookId), move = b.move === true;
    if (move && !['super_admin', 'godown_manager'].includes(a.role)) throw new ForbiddenException();
    return operation(a, b, 'barcodeLink', async (c, id) => {
      if (!(await c.query('SELECT 1 FROM books WHERE id=$1 AND active', [book])).rowCount) throw new BadRequestException('Unknown book');
      const taken = (await c.query(BOOK_BY_CODE + ' ORDER BY (book_id=$2) ASC LIMIT 1', [barcodeCandidates(code), book])).rows[0];
      const other = taken && taken.book_id !== book;
      if (other && !move) throw new ConflictException(`Barcode already linked to ${taken.title}`);
      if (a.role === 'seller' && !taken) {
        if (!(await c.query(`SELECT 1 FROM shifts s JOIN shift_members m ON m.shift_id=s.id AND m.staff_id=$1
            JOIN stock k ON k.location_id=s.location_id AND k.book_id=$2 AND k.quantity>0 WHERE s.status='open'`, [a.id, book])).rowCount)
          throw new ForbiddenException('This book is not at your open stall');
        if ((await c.query(`SELECT 1 FROM books b WHERE b.id=$1 AND (coalesce(b.isbn,'')<>'' OR EXISTS(SELECT 1 FROM book_barcodes x WHERE x.book_id=b.id))`, [book])).rowCount)
          throw new ConflictException('This book already has another barcode. Ask the stall manager.');
      }
      if (other && !(await c.query('DELETE FROM book_barcodes WHERE code = ANY($1::text[])', [barcodeCandidates(code)])).rowCount)
        throw new ConflictException(`This is the ISBN of ${taken.title}. Change it in Books first.`);
      if (!taken || other) await c.query('INSERT INTO book_barcodes(code,book_id,created_by) VALUES($1,$2,$3)', [code, book, a.id]);
      return { id, code, bookId: book };
    });
  }

  /** Create a single-use Razorpay UPI QR for the cart total. Nothing is sold until payment is confirmed. */
  @Post('payments/razorpay/start')
  async start(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const l = uuid(b.locationId), sid = uuid(b.shiftId), lines = parseSaleLines(b.lines);
    // Mixed: the customer pays cashPaise in cash; the QR is for the rest. Cash is recorded only when the QR is paid.
    const cash = b.cashPaise === undefined || b.cashPaise === null ? 0 : b.cashPaise;
    if (!Number.isSafeInteger(cash) || cash < 0) throw new BadRequestException('Invalid cashPaise');
    const disc = parseDiscount(b), offers = parseOffers(b.offers), customer = parseCustomer(b);
    if (!razorpayEnabled()) throw new ServiceUnavailableException('Razorpay is not configured');
    return operation(a, b, 'razorpayStart', async (c, id) => {
      await access(c, a, l, ['seller', 'stall_manager']);
      const shift = await openShiftFor(c, a.id, l, sid);
      const quote = await quoteCart(c, lines, offers, shift.business_date);
      await assertInStock(c, l, quote);
      const total = applyDiscount(quote.gross, disc.discountPaise, discountMaxPct(a.role));
      if (cash >= total) throw new BadRequestException('Cash part must be less than the total; use cash payment instead');
      const upi = total - cash;
      const stall = (await c.query('SELECT name FROM locations WHERE id=$1', [l])).rows[0].name;
      const expires = new Date(Date.now() + ORDER_MINUTES * 60000);
      await c.query('INSERT INTO razorpay_orders(id,location_id,shift_id,seller_id,lines,amount_paise,expires_at,cash_paise,discount_paise,discount_reason,channel,offers,customer_name,customer_phone) VALUES($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14)',
        [id, l, sid, a.id, JSON.stringify(lines), upi, expires, cash, disc.discountPaise, disc.discountReason, 'upi_qr', JSON.stringify(offers), customer.name, customer.phone]);
      const qr = await rzp('POST', '/v1/payments/qr_codes', {
        type: 'upi_qr', name: `BBT ${stall}`.slice(0, 40), usage: 'single_use', fixed_amount: true, payment_amount: upi,
        description: `Books order ${id}`, close_by: Math.floor(expires.getTime() / 1000), notes: { order_id: id },
      });
      if (!qr?.id) throw new ServiceUnavailableException('Razorpay did not return a QR');
      const qrPayload = await qrPayloadFrom(qr);
      await c.query('UPDATE razorpay_orders SET qr_id=$2, qr_image_url=$3 WHERE id=$1', [id, String(qr.id), qr.image_url ? String(qr.image_url) : null]);
      return {
        orderId: id, status: 'pending', channel: 'upi_qr', amountPaise: upi, cashPaise: cash, totalPaise: total, discountPaise: disc.discountPaise,
        qrImageUrl: qr.image_url ?? null, qrPayload, expiresAt: expires.toISOString(),
      };
    });
  }

  /**
   * Create a Razorpay Payment Link for bank/card EMI. Customer opens the link on their phone, picks an EMI plan,
   * and pays. The sale is written only when Razorpay reports the link paid (webhook or poll).
   */
  @Post('payments/razorpay/emi/start')
  async emiStart(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    if (!emiEnabled()) throw new BadRequestException('EMI is switched off for now. Use Online, Offline or Cash.');
    const l = uuid(b.locationId), sid = uuid(b.shiftId), lines = parseSaleLines(b.lines);
    const disc = parseDiscount(b), offers = parseOffers(b.offers), customer = parseCustomer(b);
    if (!razorpayEnabled()) throw new ServiceUnavailableException('Razorpay is not configured');
    return operation(a, b, 'razorpayEmiStart', async (c, id) => {
      await access(c, a, l, ['seller', 'stall_manager']);
      const shift = await openShiftFor(c, a.id, l, sid);
      const quote = await quoteCart(c, lines, offers, shift.business_date);
      await assertInStock(c, l, quote);
      const total = applyDiscount(quote.gross, disc.discountPaise, discountMaxPct(a.role));
      const min = emiMinPaise();
      if (total < min) throw new BadRequestException(`EMI needs at least ₹${(min / 100).toFixed(0)} (this cart is ₹${(total / 100).toFixed(2)})`);
      const stall = (await c.query('SELECT name FROM locations WHERE id=$1', [l])).rows[0].name;
      // Payment Links on this Razorpay account require customer.name and expire_by ≥ 15 minutes.
      const customerName = customer.name?.slice(0, 50) || 'Walk-in customer';
      const expires = new Date(Date.now() + Math.max(ORDER_MINUTES, 16) * 60000);
      await c.query('INSERT INTO razorpay_orders(id,location_id,shift_id,seller_id,lines,amount_paise,expires_at,cash_paise,discount_paise,discount_reason,channel,offers,customer_name,customer_phone) VALUES($1,$2,$3,$4,$5,$6,$7,0,$8,$9,$10,$11,$12,$13)',
        [id, l, sid, a.id, JSON.stringify(lines), total, expires, disc.discountPaise, disc.discountReason, 'emi_link', JSON.stringify(offers), customer.name, customer.phone]);
      const payer: Record<string, string> = { name: customerName };
      if (customer.phone) payer.contact = `+91${customer.phone}`;
      const link = await rzp('POST', '/v1/payment_links', {
        amount: total,
        currency: 'INR',
        accept_partial: false,
        expire_by: Math.floor(expires.getTime() / 1000),
        reference_id: id.replace(/-/g, '').slice(0, 40),
        description: `Books EMI · ${stall}`.slice(0, 2048),
        customer: payer,
        notify: { sms: false, email: false },
        reminder_enable: false,
        notes: { order_id: id, channel: 'emi' },
        // Card checkout surfaces bank EMI when EMI is enabled on the Razorpay account.
        options: { checkout: { method: { card: true, netbanking: false, wallet: false, upi: false } } },
      });
      if (!link?.id || !link?.short_url) throw new ServiceUnavailableException('Razorpay did not return a Payment Link');
      await c.query('UPDATE razorpay_orders SET payment_link_id=$2, payment_link_url=$3 WHERE id=$1',
        [id, String(link.id), String(link.short_url)]);
      return {
        orderId: id, status: 'pending', channel: 'emi_link', amountPaise: total, cashPaise: 0, totalPaise: total,
        discountPaise: disc.discountPaise, paymentLinkUrl: link.short_url, paymentLinkId: link.id, expiresAt: expires.toISOString(),
      };
    });
  }

  /** Poll from the app: confirms with Razorpay and returns pending / paid / expired / cancelled / needs_review. */
  @Get('payments/razorpay/orders/:id')
  async status(@Headers('authorization') h: string, @Param('id') idParam: string) {
    const a = await auth(h);
    const id = uuid(idParam);
    await orderFor(a, id);
    await refreshOrder(id);
    return view(await orderFor(a, id));
  }

  /** Customer gave up or switched to cash. Checks for a late payment first; then closes the QR / cancels the Payment Link. */
  @Post('payments/razorpay/cancel')
  async cancel(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const id = uuid(b.orderId);
    await orderFor(a, id);
    await pool.query('UPDATE razorpay_orders SET checked_at=NULL WHERE id=$1', [id]);
    await refreshOrder(id);
    const o = await orderFor(a, id);
    if (o.status !== 'pending') return view(o);
    if (o.channel === 'emi_link' && o.payment_link_id)
      await rzp('POST', `/v1/payment_links/${encodeURIComponent(o.payment_link_id)}/cancel`).catch(() => undefined);
    else if (o.qr_id)
      await rzp('POST', `/v1/payments/qr_codes/${encodeURIComponent(o.qr_id)}/close`).catch(() => undefined);
    await pool.query("UPDATE razorpay_orders SET status='cancelled', updated_at=now() WHERE id=$1 AND status='pending'", [id]);
    await refreshOrder(id); // a payment that landed while closing still settles (settleOrder ignores status)
    return view(await orderFor(a, id));
  }

  /** Orders that took money but could not become a sale. Admin resolves (refund in Razorpay or record manually). */
  @Get('payments/razorpay/review')
  async review(@Headers('authorization') h: string, @Query() q: any) {
    admin(await auth(h));
    const rows = (await pool.query(`SELECT o.*, l.name AS location_name, s.username AS seller FROM razorpay_orders o
      JOIN locations l ON l.id=o.location_id JOIN staff s ON s.id=o.seller_id WHERE o.status='needs_review' ORDER BY o.created_at DESC LIMIT 200`)).rows;
    return rows.map(o => ({ ...view(o), locationName: o.location_name, seller: o.seller, paidAmountPaise: num(o.paid_amount_paise), createdAt: o.created_at }));
  }

  /** Razorpay webhook: qr_code.credited (UPI QR) and payment_link.paid (EMI). Signature = HMAC-SHA256(raw body, webhook secret). */
  @Post('webhooks/razorpay')
  async webhook(@Req() req: RawBodyRequest<any>, @Headers('x-razorpay-signature') sig: string, @Body() b: any) {
    if (!verifySignature(req.rawBody, sig)) throw new UnauthorizedException('Bad signature');
    const event = b?.event;
    if (event === 'qr_code.credited') {
      const qrId = b?.payload?.qr_code?.entity?.id, p = b?.payload?.payment?.entity;
      if (!qrId || !p?.id || p.status !== 'captured') return { ok: true, ignored: 'not captured' };
      const o = (await pool.query('SELECT id FROM razorpay_orders WHERE qr_id=$1', [String(qrId)])).rows[0];
      if (!o) return { ok: true, ignored: 'unknown qr' };
      await settleOrder(o.id, { id: String(p.id), amount: Number(p.amount) });
      return { ok: true };
    }
    if (event === 'payment_link.paid') {
      const linkId = b?.payload?.payment_link?.entity?.id;
      const p = b?.payload?.payment?.entity;
      if (!linkId || !p?.id || (p.status && p.status !== 'captured')) return { ok: true, ignored: 'not captured' };
      const o = (await pool.query('SELECT id FROM razorpay_orders WHERE payment_link_id=$1', [String(linkId)])).rows[0];
      if (!o) return { ok: true, ignored: 'unknown payment link' };
      await settleOrder(o.id, { id: String(p.id), amount: Number(p.amount) });
      return { ok: true };
    }
    // Online shop (website): Standard Checkout payments carry the Razorpay order id.
    if (event === 'payment.captured' || event === 'order.paid') {
      const p = b?.payload?.payment?.entity;
      const rzpOrderId = p?.order_id || b?.payload?.order?.entity?.id;
      if (!rzpOrderId || !p?.id || p.status !== 'captured') return { ok: true, ignored: 'not captured' };
      const done = await settleShopByRazorpayOrder(String(rzpOrderId), { id: String(p.id), amount: Number(p.amount) });
      return done ? { ok: true } : { ok: true, ignored: 'unknown order' };
    }
    return { ok: true, ignored: event ?? null };
  }
}

