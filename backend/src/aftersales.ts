// After the sale: receipts (view/share text, lookup by receipt number) and part returns.
//
// A return is taken by a stall manager (or admin) in an open shift at the stall where the book was sold.
// The refund comes out of that open shift: its expected cash/UPI and sales credit drop by the refund
// (see SHIFT_MONEY_SQL), so closed shifts, their cash counts and approved incentives never change.
import { Body, Controller, Get, Post, Headers, Param, Query, BadRequestException, ConflictException, ForbiddenException, NotFoundException } from '@nestjs/common';
import { pool, uuid, str, qty, day, auth, access, operation, move, num, assertLocationAccess } from './core';
import { saleDetailFor, returnable, SHIFT_MONEY_SQL, page } from './shared';

const RETURN_WINDOW_DAYS = 30;

const rupees = (p: number) => '₹' + (p / 100).toLocaleString('en-IN', { minimumFractionDigits: p % 100 ? 2 : 0, maximumFractionDigits: 2 });
const istStamp = (d: any) => new Date(new Date(d).getTime() + 19800000).toISOString().replace('T', ' ').slice(0, 16);
export const receiptLabel = (n: number) => 'BBT-' + String(n).padStart(6, '0');

/** Plain-text receipt (fixed width) that the app shows and shares to WhatsApp / a Bluetooth printer app. */
export function receiptText(s: any): string {
  const w = 32, line = '-'.repeat(w);
  const pad = (l: string, r: string) => { const space = Math.max(1, w - l.length - r.length); return l + ' '.repeat(space) + r; };
  const out = [
    'BHAKTIVEDANTA BOOK TRUST', 'ISKCON Tirupati', s.locationName, line,
    `Receipt ${receiptLabel(s.receiptNo)}`, `Date    ${istStamp(s.clientCreatedAt || s.createdAt)}`, `Seller  ${s.seller}`,
    ...(s.customerName ? [`Name    ${s.customerName}`.slice(0, w)] : []), line,
  ];
  for (const l of s.lines) {
    out.push(l.title.slice(0, w));
    out.push(pad(`  ${l.quantity} x ${rupees(l.pricePaise)}`, rupees(l.lineTotalPaise)));
  }
  if (s.offers?.length) {
    out.push(line, 'FREE WITH THIS PURCHASE');
    for (const o of s.offers) out.push(pad(`  ${o.quantity} x ${o.title}`.slice(0, w - 5), 'FREE'));
  }
  if (s.discountPaise > 0) {
    out.push(line, pad('SUBTOTAL', rupees(s.grossPaise)), pad('DISCOUNT', '-' + rupees(s.discountPaise)));
    if (s.discountReason) out.push(('  ' + s.discountReason).slice(0, w));
  }
  out.push(line, pad('TOTAL', rupees(s.totalPaise)));
  if (s.donationPaise > 0) out.push(pad('  Includes donation', rupees(s.donationPaise)));
  for (const p of s.payments) out.push(pad(`  Paid by ${p.method.toUpperCase()}`, rupees(p.amountPaise)));
  if (s.voidedAt) out.push(line, '*** SALE CANCELLED ***', `Refunded ${rupees(s.totalPaise)}`);
  for (const r of s.returns) out.push(line, `Return ${istStamp(r.createdAt)}`, pad(`  Refund by ${r.refundMethod.toUpperCase()}`, '-' + rupees(r.refundPaise)));
  if (s.returnedPaise > 0 && !s.voidedAt) out.push(pad('NET PAID', rupees(s.totalPaise - s.returnedPaise)));
  out.push(line, 'Thank you! Hare Krishna', 'Books are the basis.');
  return out.join('\n');
}

@Controller()
export class AfterSalesApi {
  /** Receipt for a sale: the sale detail plus a ready-to-share text block. */
  @Get('sales/:id/receipt')
  async receipt(@Headers('authorization') h: string, @Param('id') id: string) {
    const s = await saleDetailFor(await auth(h), uuid(id));
    return { ...s, receiptLabel: receiptLabel(s.receiptNo), text: receiptText(s) };
  }

  /** Find a sale by the number on the customer's receipt (accepts "BBT-000123" or "123"). */
  @Get('sales/by-receipt/:no')
  async byReceipt(@Headers('authorization') h: string, @Param('no') raw: string) {
    const a = await auth(h);
    const n = Number(String(raw).toUpperCase().replace(/^BBT-?/, '').replace(/^0+(?=\d)/, ''));
    if (!Number.isSafeInteger(n) || n <= 0) throw new BadRequestException('Invalid receipt number');
    const r = (await pool.query('SELECT id FROM sales WHERE receipt_no=$1', [n])).rows[0];
    if (!r) throw new NotFoundException('No sale with that receipt number');
    const s = await saleDetailFor(a, r.id);
    return { ...s, receiptLabel: receiptLabel(s.receiptNo), text: receiptText(s) };
  }

  /**
   * Return some books from a sale: {requestId, saleId, shiftId, lines:[{bookId, quantity}], refundMethod: cash|upi, reason}.
   * Stall manager of the sale's stall (or admin), within 30 days, in an open shift at that stall.
   */
  @Post('returns')
  async createReturn(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    if (a.role !== 'super_admin' && a.role !== 'stall_manager') throw new ForbiddenException('Only a stall manager can take returns');
    const saleId = uuid(b.saleId), shiftId = uuid(b.shiftId), reason = str(b.reason, 500);
    if (!['cash', 'upi'].includes(b.refundMethod)) throw new BadRequestException('refundMethod must be cash or upi');
    if (!Array.isArray(b.lines) || !b.lines.length || b.lines.length > 100) throw new BadRequestException('lines must have 1-100 entries');
    const want = b.lines.map((x: any) => ({ book: uuid(x?.bookId), q: qty(x?.quantity) })).sort((x: any, y: any) => x.book.localeCompare(y.book));
    if (new Set(want.map((x: any) => x.book)).size !== want.length) throw new BadRequestException('Duplicate book');
    return operation(a, b, 'saleReturn', async (c, id) => {
      // Lock order matches shift close and void: shift first, then the sale.
      const shift = (await c.query('SELECT * FROM shifts WHERE id=$1 FOR UPDATE', [shiftId])).rows[0];
      if (!shift || shift.status !== 'open') throw new ConflictException('Open shift required to take a return');
      const sale = (await c.query('SELECT * FROM sales WHERE id=$1 FOR UPDATE', [saleId])).rows[0];
      if (!sale) throw new NotFoundException('Unknown sale');
      if (sale.location_id !== shift.location_id) throw new ConflictException('Returns are taken at the stall where the book was sold');
      await access(c, a, sale.location_id, ['stall_manager']);
      if (sale.voided_at) throw new ConflictException('This sale was cancelled (voided); nothing to return');
      if (Date.now() - new Date(sale.created_at).getTime() > RETURN_WINDOW_DAYS * 86400000) throw new ConflictException(`Returns are accepted within ${RETURN_WINDOW_DAYS} days`);
      const left = await returnable(c, saleId);
      let refundGross = 0;
      for (const x of want) {
        const l = left.get(x.book);
        if (!l) throw new BadRequestException('Book is not on this sale');
        if (x.q > l.sold - l.returned) throw new ConflictException(`Only ${l.sold - l.returned} of ${l.title} can still be returned`);
        refundGross += x.q * l.price;
      }
      // A discounted sale refunds in proportion to what was actually paid; the last return pays out the exact remainder.
      // Extra paid at the maximum price was given as free items or donation, so at most the books' normal price is refunded.
      const gross = [...left.values()].reduce((t, l) => t + l.sold * l.price, 0);
      const charged = [...left.values()].reduce((t, l) => t + l.sold * l.charged, 0);
      const paid = Math.min(gross, charged - num(sale.discount_paise));
      let refund = refundGross;
      if (paid < gross) {
        const unitsAfter = [...left.values()].reduce((t, l) => t + l.sold - l.returned, 0) - want.reduce((t: number, x: any) => t + x.q, 0);
        const prev = num((await c.query('SELECT COALESCE(SUM(refund_paise),0) AS r FROM sale_returns WHERE sale_id=$1', [saleId])).rows[0].r);
        refund = unitsAfter === 0 ? paid - prev : Number((BigInt(refundGross) * BigInt(paid)) / BigInt(gross));
      }
      if (!Number.isSafeInteger(refund) || refund <= 0) throw new BadRequestException('Nothing to refund');
      const money = (await c.query(SHIFT_MONEY_SQL, [shiftId])).rows[0];
      const available = num(b.refundMethod === 'cash' ? money.cash : money.upi);
      if (refund > available) throw new ConflictException(`This shift has taken only ${rupees(available)} by ${b.refundMethod}; refund by the other method or ask the admin`);
      await c.query('INSERT INTO sale_returns(id,sale_id,location_id,shift_id,refund_method,refund_paise,reason,created_by) VALUES($1,$2,$3,$4,$5,$6,$7,$8)',
        [id, saleId, sale.location_id, shiftId, b.refundMethod, refund, reason, a.id]);
      for (const x of want) {
        await c.query('INSERT INTO sale_return_lines(return_id,book_id,quantity,price_paise) VALUES($1,$2,$3,$4)', [id, x.book, x.q, left.get(x.book)!.price]);
        await move(c, a, sale.location_id, x.book, x.q, 'sale_return', id);
      }
      return { id, saleId, refundPaise: refund, refundMethod: b.refundMethod, units: want.reduce((t: number, x: any) => t + x.q, 0) };
    });
  }

  /** Returns taken in a date range (IST). Admin/auditor: all stalls; stall manager: own stalls (locationId required). */
  @Get('returns')
  async listReturns(@Headers('authorization') h: string, @Query() q: any) {
    const a = await auth(h);
    const from = day(q.from), to = day(q.to);
    if (from > to) throw new BadRequestException('Invalid date range');
    const loc = q.locationId ? uuid(q.locationId) : null;
    if (!['super_admin', 'auditor'].includes(a.role)) {
      if (a.role !== 'stall_manager' || !loc) throw new ForbiddenException();
      await assertLocationAccess(a, loc);
    }
    const { limit, offset } = page(q);
    const rows = (await pool.query(`SELECT r.id, r.sale_id AS "saleId", s.receipt_no AS "receiptNo", r.location_id AS "locationId", l.name AS "locationName",
        r.refund_method AS "refundMethod", r.refund_paise AS "refundPaise", r.reason, r.created_at AS "createdAt", w.username AS "by",
        (SELECT string_agg(sl.title_snapshot||' × '||rl.quantity, ', ' ORDER BY sl.title_snapshot) FROM sale_return_lines rl
           JOIN sale_lines sl ON sl.sale_id=r.sale_id AND sl.book_id=rl.book_id WHERE rl.return_id=r.id) AS "linesSummary"
      FROM sale_returns r JOIN sales s ON s.id=r.sale_id JOIN locations l ON l.id=r.location_id JOIN staff w ON w.id=r.created_by
      WHERE ((r.created_at AT TIME ZONE 'Asia/Kolkata')::date) BETWEEN $1::date AND $2::date AND ($3::uuid IS NULL OR r.location_id=$3)
      ORDER BY r.created_at DESC LIMIT $4 OFFSET $5`, [from, to, loc, limit, offset])).rows;
    return rows.map((r: any) => ({ ...r, refundPaise: num(r.refundPaise), receiptNo: num(r.receiptNo), receiptLabel: receiptLabel(num(r.receiptNo)) }));
  }
}
