// Shared helpers for shift money and dates (moved from main.ts).
import { Body, Controller, Get, Post, Headers, HttpException, BadRequestException, UnauthorizedException, ForbiddenException, ConflictException, ServiceUnavailableException, Query, Param, NotFoundException } from '@nestjs/common';
import { pool, hash, uuid, str, qty, day, password, verify, auth, admin, access, assertLocationAccess, tx, operation, location, move, money, lockedShift, equalCredit, num } from './core';
import type { Actor, PoolClient } from './core';

/**
 * Money a shift is accountable for: payments on its live (non-voided) sales minus refunds for returns taken in
 * that shift, by method. Used by shift close (expected cash/UPI, sales credit) and incentive estimates.
 */
export const SHIFT_MONEY_SQL = `SELECT
  COALESCE((SELECT SUM(p.amount_paise) FROM sale_payments p JOIN live_sales s ON s.id=p.sale_id WHERE s.shift_id=$1 AND p.method='cash'),0)
    - COALESCE((SELECT SUM(r.refund_paise) FROM sale_returns r WHERE r.shift_id=$1 AND r.refund_method='cash'),0) AS cash,
  COALESCE((SELECT SUM(p.amount_paise) FROM sale_payments p JOIN live_sales s ON s.id=p.sale_id WHERE s.shift_id=$1 AND p.method IN ('upi','emi')),0)
    - COALESCE((SELECT SUM(r.refund_paise) FROM sale_returns r WHERE r.shift_id=$1 AND r.refund_method='upi'),0) AS upi`;

/** limit (1-500, default 200) and offset (0-100000) query parameters for long lists. */
export function page(q: any): { limit: number; offset: number } {
  const limit = q?.limit === undefined || q.limit === '' ? 200 : Number(q.limit);
  const offset = q?.offset === undefined || q.offset === '' ? 0 : Number(q.offset);
  if (!Number.isInteger(limit) || limit < 1 || limit > 500) throw new BadRequestException('limit must be 1-500');
  if (!Number.isInteger(offset) || offset < 0 || offset > 100000) throw new BadRequestException('offset must be 0-100000');
  return { limit, offset };
}

/** Who may look at a sale: admin/auditor, the seller who rang it, or a stall manager of that stall. */
export async function assertCanSeeSale(a: Actor, sale: { seller_id: string; location_id: string }) {
  if (a.role === 'super_admin' || a.role === 'auditor' || sale.seller_id === a.id) return;
  const ok = a.role === 'stall_manager' && (await pool.query('SELECT 1 FROM staff_locations WHERE staff_id=$1 AND location_id=$2', [a.id, sale.location_id])).rowCount;
  if (!ok) throw new ForbiddenException();
}

/**
 * Units of each book still returnable on a sale (sold minus already returned). price is the book's normal (minimum) price:
 * the extra paid at the maximum price went to free offers or donation and is not refunded. charged is what was billed.
 */
export async function returnable(c: PoolClient | typeof pool, saleId: string): Promise<Map<string, { sold: number; returned: number; price: number; charged: number; title: string }>> {
  const rows = (await c.query(`SELECT l.book_id, l.quantity, l.price_paise, COALESCE(l.base_price_paise, l.price_paise) AS base_paise, l.title_snapshot,
      COALESCE((SELECT SUM(rl.quantity) FROM sale_return_lines rl JOIN sale_returns r ON r.id=rl.return_id WHERE r.sale_id=l.sale_id AND rl.book_id=l.book_id),0)::int AS returned
    FROM sale_lines l WHERE l.sale_id=$1 ORDER BY l.book_id`, [saleId])).rows;
  return new Map(rows.map((r: any) => [r.book_id, { sold: r.quantity, returned: r.returned, price: r.base_paise, charged: r.price_paise, title: r.title_snapshot }]));
}

export async function saleDetailFor(a: Actor, id: string) {
  const s = (await pool.query(`SELECT s.*, l.name AS location_name, w.username, w.display_name,
      (SELECT COALESCE(SUM(quantity::bigint*price_paise),0) FROM sale_lines WHERE sale_id=s.id) AS gross_paise
    FROM sales s JOIN locations l ON l.id=s.location_id JOIN staff w ON w.id=s.seller_id WHERE s.id=$1`, [id])).rows[0];
  if (!s) throw new NotFoundException('Unknown sale');
  await assertCanSeeSale(a, s);
  const left = await returnable(pool, id);
  const lines = (await pool.query(`SELECT book_id AS "bookId",quantity,price_paise AS "pricePaise",COALESCE(base_price_paise,price_paise) AS "basePricePaise",title_snapshot AS title,
      (quantity::bigint*price_paise) AS "lineTotalPaise" FROM sale_lines WHERE sale_id=$1 ORDER BY title_snapshot`, [id])).rows
    .map((l: any) => ({ ...l, lineTotalPaise: num(l.lineTotalPaise), returnedQty: left.get(l.bookId)?.returned ?? 0 }));
  const offers = (await pool.query(`SELECT book_id AS "bookId",quantity,price_paise AS "pricePaise",title_snapshot AS title FROM sale_offer_lines WHERE sale_id=$1 ORDER BY title_snapshot`, [id])).rows;
  const pays = (await pool.query('SELECT method,amount_paise,qr_code_id,razorpay_payment_id FROM sale_payments WHERE sale_id=$1 ORDER BY method', [id])).rows
    .map((p: any) => ({ method: p.method, amountPaise: num(p.amount_paise), qrCodeId: p.qr_code_id, razorpayPaymentId: p.razorpay_payment_id }));
  const returns = (await pool.query(`SELECT r.id, r.refund_method AS "refundMethod", r.refund_paise AS "refundPaise", r.reason, r.created_at AS "createdAt", w.username AS "by",
      (SELECT json_agg(json_build_object('bookId',rl.book_id,'quantity',rl.quantity,'pricePaise',rl.price_paise) ORDER BY rl.book_id) FROM sale_return_lines rl WHERE rl.return_id=r.id) AS lines
    FROM sale_returns r JOIN staff w ON w.id=r.created_by WHERE r.sale_id=$1 ORDER BY r.created_at`, [id])).rows
    .map((r: any) => ({ ...r, refundPaise: num(r.refundPaise) }));
  return {
    id: s.id, receiptNo: num(s.receipt_no), locationId: s.location_id, locationName: s.location_name, sellerId: s.seller_id,
    seller: s.display_name || s.username, paymentMethod: s.payment_method, shiftId: s.shift_id, createdAt: s.created_at,
    clientCreatedAt: s.client_created_at, voidedAt: s.voided_at, voidReason: s.void_reason, grossPaise: num(s.gross_paise), discountPaise: num(s.discount_paise),
    discountReason: s.discount_reason ?? null, totalPaise: num(s.gross_paise) - num(s.discount_paise),
    returnedPaise: returns.reduce((t: number, r: any) => t + r.refundPaise, 0), lines, offers,
    offerPoolPaise: num(s.offer_pool_paise), offerValuePaise: num(s.offer_value_paise), donationPaise: num(s.donation_paise),
    customerName: s.customer_name ?? null, customerPhone: s.customer_phone ?? null, payments: pays, payment: pays[0] ?? null, returns,
  };
}

export function asDay(v:any):string{if(!v)return '';if(v instanceof Date){const y=v.getFullYear(),m=String(v.getMonth()+1).padStart(2,'0'),d=String(v.getDate()).padStart(2,'0');return `${y}-${m}-${d}`;}const s=String(v);return /^\d{4}-\d{2}-\d{2}/.test(s)?s.slice(0,10):s;}
export async function computeShiftShare(shiftId:string,staffId:string){const shift=(await pool.query('SELECT * FROM shifts WHERE id=$1',[shiftId])).rows[0];if(!shift)throw new BadRequestException('Unknown shift');const members=(await pool.query('SELECT m.staff_id,r.rate_bps FROM shift_members m LEFT JOIN shift_member_rates r USING(shift_id,staff_id) WHERE m.shift_id=$1 ORDER BY m.staff_id',[shiftId])).rows;const idx=members.findIndex((m:any)=>m.staff_id===staffId);if(idx<0)throw new ForbiddenException('Not a shift member');const pay=(await pool.query(`SELECT cash, upi, cash+upi AS total FROM (${SHIFT_MONEY_SQL}) m`,[shiftId])).rows[0];const books=(await pool.query('SELECT COALESCE(SUM(l.quantity),0)::int AS books,COUNT(DISTINCT s.id)::int AS txns FROM live_sales s JOIN sale_lines l ON l.sale_id=s.id WHERE s.shift_id=$1',[shiftId])).rows[0];const total=BigInt(pay.total);const divisor=BigInt((await pool.query('SELECT credit_divisor FROM payroll_settings')).rows[0]?.credit_divisor??2);const att=(await pool.query('SELECT bool_or(staff_id=$2 AND NOT auto_closed) AS me,count(*)::int AS n FROM shift_attendance WHERE shift_id=$1',[shiftId,staffId])).rows[0];const counts=!att.n||!!att.me;const credit=counts?total/divisor:0n;const rate=Number(members[idx].rate_bps??shift.rate_bps??0);const incentive=0n;const closed=(await pool.query('SELECT sales_credit_paise,incentive_paise,rate_bps,approved_at FROM incentive_allocations WHERE shift_id=$1 AND staff_id=$2',[shiftId,staffId])).rows[0];return {shift,members:members.length,memberIndex:idx,shiftSalesPaise:num(pay.total),cashPaise:num(pay.cash),upiPaise:num(pay.upi),booksDistributed:num(books.books),txnCount:num(books.txns),allocatedSalesCreditPaise:closed?num(closed.sales_credit_paise):num(credit),estimatedIncentivePaise:closed?num(closed.incentive_paise):num(incentive),finalIncentivePaise:closed?num(closed.incentive_paise):0,approvedIncentivePaise:closed&&closed.approved_at?num(closed.incentive_paise):0,rateBps:closed?num(closed.rate_bps):rate,approved:!!(closed&&closed.approved_at),status:shift.status};}
