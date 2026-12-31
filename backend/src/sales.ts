// Sale voids and management reports.
// A void is allowed only while the sale's shift is still open, so shift close, cash expectations and
// incentives never need re-computing: every total reads the live_sales view (voided sales excluded).
import { Body, Controller, Get, Post, Headers, Query, BadRequestException, ConflictException, ForbiddenException, NotFoundException } from '@nestjs/common';
import { pool, uuid, str, day, auth, operation, move, num, assertLocationAccess } from './core';
import type { Actor } from './core';

const MAX_RANGE_DAYS = 92;
const IST_DAY = (col: string) => `((${col} AT TIME ZONE 'Asia/Kolkata')::date)`;
const PRICE_SQL = (book: string) => `coalesce((SELECT pp.price_paise FROM product_prices pp JOIN price_lists pl ON pl.id=pp.price_list_id
  WHERE pp.book_id=${book}.id AND pl.name='STANDARD' AND pl.active AND pp.effective_from<=(now() AT TIME ZONE 'Asia/Kolkata')::date
  ORDER BY pp.effective_from DESC LIMIT 1), ${book}.price_paise)`;

const reportRoles = (a: Actor) => {
  if (a.role !== 'super_admin' && a.role !== 'auditor') throw new ForbiddenException();
};

function range(q: any): { from: string; to: string } {
  const from = day(q.from), to = day(q.to);
  const span = (Date.parse(to) - Date.parse(from)) / 86400000;
  if (span < 0 || span > MAX_RANGE_DAYS) throw new BadRequestException(`Date range must be 0-${MAX_RANGE_DAYS} days`);
  return { from, to };
}

const optLocation = (v: any): string | null => (v === undefined || v === null || v === '' ? null : uuid(v));

@Controller()
export class SalesApi {
  /** Void a whole sale while its shift is open. Seller who rang it, a stall manager of the stall, or admin. */
  @Post('sales/void')
  async voidSale(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const saleId = uuid(b.saleId);
    const reason = str(b.reason, 500);
    return operation(a, b, 'saleVoid', async (c, id) => {
      const sale = (await c.query('SELECT * FROM sales WHERE id=$1', [saleId])).rows[0];
      if (!sale) throw new NotFoundException('Unknown sale');
      // Lock the shift first (same order as shift close) so a void cannot race a close.
      const shift = sale.shift_id ? (await c.query('SELECT status FROM shifts WHERE id=$1 FOR UPDATE', [sale.shift_id])).rows[0] : null;
      const locked = (await c.query('SELECT voided_at FROM sales WHERE id=$1 FOR UPDATE', [saleId])).rows[0];
      if (locked.voided_at) throw new ConflictException('Sale already voided');
      if (a.role !== 'super_admin') {
        const own = sale.seller_id === a.id && (a.role === 'seller' || a.role === 'stall_manager');
        const manager = a.role === 'stall_manager' &&
          (await c.query('SELECT 1 FROM staff_locations WHERE staff_id=$1 AND location_id=$2', [a.id, sale.location_id])).rowCount;
        if (!own && !manager) throw new ForbiddenException();
      }
      if (!shift || shift.status !== 'open') throw new ConflictException('Only sales in an open shift can be voided');
      if ((await c.query('SELECT 1 FROM sale_returns WHERE sale_id=$1', [saleId])).rowCount)
        throw new ConflictException('Some books from this sale were already returned; return the rest instead of voiding');
      const lines = (await c.query('SELECT book_id, quantity FROM sale_lines WHERE sale_id=$1 ORDER BY book_id', [saleId])).rows;
      const free = (await c.query('SELECT book_id, quantity FROM sale_offer_lines WHERE sale_id=$1 ORDER BY book_id', [saleId])).rows;
      for (const l of [...lines, ...free]) await move(c, a, sale.location_id, l.book_id, l.quantity, 'sale_void', saleId);
      await c.query('UPDATE sales SET voided_at=now(), voided_by=$2, void_reason=$3 WHERE id=$1', [saleId, a.id, reason]);
      const total = (await c.query('SELECT COALESCE(SUM(amount_paise),0) AS t FROM sale_payments WHERE sale_id=$1', [saleId])).rows[0];
      return { id, saleId, refundPaise: num(total.t), method: sale.payment_method, restoredUnits: lines.reduce((s: number, l: any) => s + l.quantity, 0) };
    });
  }

  /** Sales by day × stall, top titles and totals for a date range (IST). Voided sales are counted separately. */
  @Get('reports/sales-summary')
  async salesSummary(@Headers('authorization') h: string, @Query() q: any) {
    reportRoles(await auth(h));
    const { from, to } = range(q);
    const loc = optLocation(q.locationId);
    const args = [from, to, loc];
    const where = `${IST_DAY('s.created_at')} BETWEEN $1::date AND $2::date AND ($3::uuid IS NULL OR s.location_id=$3)`;
    const byDay = (await pool.query(`SELECT ${IST_DAY('s.created_at')}::text AS day, s.location_id, l.name AS location_name,
        count(*) FILTER (WHERE s.voided_at IS NULL)::int AS txns,
        count(*) FILTER (WHERE s.voided_at IS NOT NULL)::int AS voided,
        COALESCE(SUM((SELECT SUM(quantity) FROM sale_lines WHERE sale_id=s.id)) FILTER (WHERE s.voided_at IS NULL),0)::int AS books,
        COALESCE(SUM(p.amount_paise) FILTER (WHERE s.voided_at IS NULL AND p.method='cash'),0) AS cash_paise,
        COALESCE(SUM(p.amount_paise) FILTER (WHERE s.voided_at IS NULL AND p.method IN ('upi','emi')),0) AS upi_paise,
        COALESCE(SUM(p.amount_paise) FILTER (WHERE s.voided_at IS NULL AND p.qr_code_id IS NOT NULL),0) AS offline_paise
      FROM sales s JOIN locations l ON l.id=s.location_id LEFT JOIN sale_payments p ON p.sale_id=s.id
      WHERE ${where} GROUP BY 1, s.location_id, l.name ORDER BY 1 DESC, l.name`, args)).rows
      .map((r: any) => ({ ...r, cash_paise: num(r.cash_paise), upi_paise: num(r.upi_paise), offline_paise: num(r.offline_paise), total_paise: num(r.cash_paise) + num(r.upi_paise) }));
    const byTitle = (await pool.query(`SELECT sl.book_id, b.title, b.language, SUM(sl.quantity)::int AS books,
        SUM(sl.quantity::bigint*sl.price_paise) AS total_paise
      FROM live_sales s JOIN sale_lines sl ON sl.sale_id=s.id JOIN books b ON b.id=sl.book_id
      WHERE ${where} GROUP BY sl.book_id, b.title, b.language ORDER BY books DESC, b.title LIMIT 50`, args)).rows
      .map((r: any) => ({ ...r, total_paise: num(r.total_paise) }));
    // Returns count on the day (and stall) they were taken, not on the original sale's day.
    const refunds = (await pool.query(`SELECT ${IST_DAY('r.created_at')}::text AS day, r.location_id,
        COALESCE(SUM(r.refund_paise),0) AS refund_paise, COALESCE(SUM((SELECT SUM(quantity) FROM sale_return_lines WHERE return_id=r.id)),0)::int AS books_returned
      FROM sale_returns r WHERE ${IST_DAY('r.created_at')} BETWEEN $1::date AND $2::date AND ($3::uuid IS NULL OR r.location_id=$3)
      GROUP BY 1, r.location_id`, args)).rows;
    // Discounts, donations and free offer items (live sales only), by day and stall.
    const discounts = (await pool.query(`SELECT ${IST_DAY('s.created_at')}::text AS day, s.location_id,
        COALESCE(SUM(s.discount_paise),0)::bigint AS discount_paise, count(*) FILTER (WHERE s.discount_paise > 0)::int AS discounted,
        COALESCE(SUM(s.donation_paise),0)::bigint AS donation_paise, COALESCE(SUM(s.offer_value_paise),0)::bigint AS offer_value_paise
      FROM live_sales s WHERE ${where} GROUP BY 1, s.location_id`, args)).rows;
    const refundKey = (d: string, l: string) => `${d}|${l}`;
    const discountBy = new Map<string, any>(discounts.map((r: any) => [refundKey(r.day, r.location_id), r]));
    const refundBy = new Map<string, any>(refunds.map((r: any) => [refundKey(r.day, r.location_id), r]));
    for (const r of byDay) {
      const x = refundBy.get(refundKey(r.day, r.location_id));
      r.refund_paise = x ? num(x.refund_paise) : 0;
      r.books_returned = x ? x.books_returned : 0;
      r.net_paise = r.total_paise - r.refund_paise;
      const dd = discountBy.get(refundKey(r.day, r.location_id));
      r.discount_paise = dd ? num(dd.discount_paise) : 0;
      r.discounted = dd ? dd.discounted : 0;
      r.donation_paise = dd ? num(dd.donation_paise) : 0;
      r.offer_value_paise = dd ? num(dd.offer_value_paise) : 0;
    }
    const totals = byDay.reduce((t: any, r: any) => ({
      txns: t.txns + r.txns, voided: t.voided + r.voided, books: t.books + r.books,
      cash_paise: t.cash_paise + r.cash_paise, upi_paise: t.upi_paise + r.upi_paise, offline_paise: t.offline_paise + r.offline_paise, total_paise: t.total_paise + r.total_paise,
    }), { txns: 0, voided: 0, books: 0, cash_paise: 0, upi_paise: 0, offline_paise: 0, total_paise: 0 });
    totals.refund_paise = refunds.reduce((t: number, r: any) => t + num(r.refund_paise), 0);
    totals.books_returned = refunds.reduce((t: number, r: any) => t + r.books_returned, 0);
    totals.net_paise = totals.total_paise - totals.refund_paise;
    totals.discount_paise = discounts.reduce((t: number, r: any) => t + num(r.discount_paise), 0);
    totals.donation_paise = discounts.reduce((t: number, r: any) => t + num(r.donation_paise), 0);
    totals.offer_value_paise = discounts.reduce((t: number, r: any) => t + num(r.offer_value_paise), 0);
    totals.discounted = discounts.reduce((t: number, r: any) => t + r.discounted, 0);
    return { from, to, locationId: loc, totals, byDay, byTitle };
  }

  /** Units and value (current STANDARD price) of stock held at each active location. */
  @Get('reports/stock-value')
  async stockValue(@Headers('authorization') h: string) {
    reportRoles(await auth(h));
    const rows = (await pool.query(`SELECT l.id, l.name, l.kind,
        count(s.book_id) FILTER (WHERE s.quantity>0)::int AS titles,
        COALESCE(SUM(s.quantity),0)::bigint AS units,
        COALESCE(SUM(s.quantity::bigint * GREATEST(${PRICE_SQL('b')},0)),0) AS value_paise,
        COALESCE(SUM(s.quantity) FILTER (WHERE ${PRICE_SQL('b')}<=0),0)::bigint AS unpriced_units
      FROM locations l LEFT JOIN stock s ON s.location_id=l.id LEFT JOIN books b ON b.id=s.book_id
      WHERE l.active GROUP BY l.id, l.name, l.kind ORDER BY l.kind, l.name`)).rows
      .map((r: any) => ({ ...r, units: num(r.units), value_paise: num(r.value_paise), unpriced_units: num(r.unpriced_units) }));
    const total = rows.reduce((t: any, r: any) => ({ units: t.units + r.units, value_paise: t.value_paise + r.value_paise }), { units: 0, value_paise: 0 });
    return { locations: rows, total };
  }

  /**
   * Reorder list: titles sold at a stall in the last 30 days whose stall quantity is at or below the threshold,
   * with what the godown(s) can supply. Admin/auditor/godown keeper see any stall; stall staff only their own.
   */
  @Get('reports/low-stock')
  async lowStock(@Headers('authorization') h: string, @Query() q: any) {
    const a = await auth(h);
    const loc = optLocation(q.locationId);
    const threshold = q.threshold === undefined || q.threshold === '' ? 3 : Number(q.threshold);
    if (!Number.isInteger(threshold) || threshold < 0 || threshold > 1000) throw new BadRequestException('Invalid threshold');
    const wide = ['super_admin', 'auditor', 'godown_manager'].includes(a.role);
    if (!loc && !wide) throw new BadRequestException('locationId required');
    if (loc && !wide) await assertLocationAccess(a, loc);
    const rows = (await pool.query(`WITH sold AS (
        SELECT s.location_id, sl.book_id, SUM(sl.quantity)::int AS sold_30d
        FROM live_sales s JOIN sale_lines sl ON sl.sale_id=s.id
        WHERE s.created_at >= now() - interval '30 days' AND ($1::uuid IS NULL OR s.location_id=$1)
        GROUP BY s.location_id, sl.book_id)
      SELECT sold.location_id, l.name AS location_name, sold.book_id, b.title, b.language, b.sku, sold.sold_30d,
        COALESCE(st.quantity,0)::int AS stall_qty,
        COALESCE((SELECT SUM(g.quantity) FROM stock g JOIN locations gl ON gl.id=g.location_id
                  WHERE g.book_id=sold.book_id AND gl.kind='godown' AND gl.active),0)::int AS godown_qty
      FROM sold JOIN locations l ON l.id=sold.location_id AND l.active AND l.kind='stall'
      JOIN books b ON b.id=sold.book_id AND b.active
      LEFT JOIN stock st ON st.location_id=sold.location_id AND st.book_id=sold.book_id
      WHERE COALESCE(st.quantity,0) <= $2
      ORDER BY l.name, sold.sold_30d DESC, b.title LIMIT 1000`, [loc, threshold])).rows;
    return { threshold, rows };
  }

  /** Shift closings with expected vs counted cash / declared UPI. onlyMismatch=true hides balanced shifts. */
  @Get('reports/cash-differences')
  async cashDifferences(@Headers('authorization') h: string, @Query() q: any) {
    reportRoles(await auth(h));
    const { from, to } = range(q);
    const loc = optLocation(q.locationId);
    const only = q.onlyMismatch === 'true';
    const rows = (await pool.query(`SELECT sh.id AS shift_id, sh.business_date::text AS business_date, sh.location_id, l.name AS location_name,
        c.expected_cash_paise, c.counted_cash_paise, (c.counted_cash_paise - c.expected_cash_paise) AS cash_diff_paise,
        c.expected_upi_paise, c.declared_upi_paise, (c.declared_upi_paise - c.expected_upi_paise) AS upi_diff_paise,
        w.username AS closed_by, c.closed_at, c.notes,
        EXISTS(SELECT 1 FROM incentive_allocations i WHERE i.shift_id=sh.id AND i.approved_at IS NOT NULL) AS approved
      FROM shift_closings c JOIN shifts sh ON sh.id=c.shift_id JOIN locations l ON l.id=sh.location_id JOIN staff w ON w.id=c.closed_by
      WHERE sh.business_date BETWEEN $1::date AND $2::date AND ($3::uuid IS NULL OR sh.location_id=$3)
        AND (NOT $4 OR c.counted_cash_paise<>c.expected_cash_paise OR c.declared_upi_paise<>c.expected_upi_paise)
      ORDER BY sh.business_date DESC, l.name LIMIT 1000`, [from, to, loc, only])).rows;
    const fields = ['expected_cash_paise', 'counted_cash_paise', 'cash_diff_paise', 'expected_upi_paise', 'declared_upi_paise', 'upi_diff_paise'];
    const mapped = rows.map((r: any) => ({ ...r, ...Object.fromEntries(fields.map(f => [f, num(r[f])])) }));
    const net = mapped.reduce((t: any, r: any) => ({ cash_diff_paise: t.cash_diff_paise + r.cash_diff_paise, upi_diff_paise: t.upi_diff_paise + r.upi_diff_paise }), { cash_diff_paise: 0, upi_diff_paise: 0 });
    return { from, to, rows: mapped, net };
  }
}
