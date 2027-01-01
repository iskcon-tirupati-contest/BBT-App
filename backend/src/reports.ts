// Reports for a period: per stall and day, per staff member (also their own), and per book. The app and the web admin
// make the PDF from these answers.
import { BadRequestException, Controller, ForbiddenException, Get, Headers, NotFoundException, Param, Query } from '@nestjs/common';
import { auth, day, num, pool, uuid } from './core';
import type { Actor } from './core';
import { SHIFT_MONEY_SQL } from './shared';
import { incentiveOf, payrollSettings } from './payroll';
import { approvedMinutes, extraMinutes } from './extensions';

const MAX_DAYS = 366;
const IST = (col: string) => `(${col} AT TIME ZONE 'Asia/Kolkata')::date`;
const NAME = 'coalesce(p.full_name, w.display_name, w.username)';
const reader = (a: Actor) => { if (!['super_admin', 'auditor'].includes(a.role)) throw new ForbiddenException(); };
const optId = (v: any): string | null => (v === undefined || v === null || v === '' ? null : uuid(v));
const today = () => new Date(Date.now() + 19800000).toISOString().slice(0, 10);
const nextDay = (d: string) => new Date(Date.parse(d) + 86400000).toISOString().slice(0, 10);
const minutes = (from: any, to: any) => (from && to ? Math.max(0, Math.round((new Date(to).getTime() - new Date(from).getTime()) / 60000)) : 0);

function period(q: any) {
  const from = q?.from ? day(q.from) : today(), to = q?.to ? day(q.to) : from;
  const span = (Date.parse(to) - Date.parse(from)) / 86400000;
  if (!(span >= 0 && span <= MAX_DAYS)) throw new BadRequestException(`Choose a period of up to ${MAX_DAYS} days`);
  return { from, to };
}

/** One row per person and shift, with their times and photos. $1..$2 = days, $3 = stall or null, $4 = person or null. */
const PEOPLE = `SELECT s.id AS shift_id, s.business_date::text AS day, s.location_id, l.name AS location_name, s.starts_at, s.ends_at, s.status AS shift_status,
    m.staff_id, ${NAME} AS name, w.employee_code, a.checkin_at, a.checkout_at, a.checkin_photo, a.checkout_photo, coalesce(a.auto_closed,false) AS auto_closed,
    a.checkin_distance_m, a.checkout_distance_m, a.checkout_by IS NOT NULL AND a.checkout_by<>m.staff_id AS closed_by_other,
    ${approvedMinutes('m.staff_id')} AS approved_minutes, ${extraMinutes('m.staff_id')} AS extra_minutes,
    (s.ends_at<now()) AS past, EXISTS(SELECT 1 FROM shift_attendance x WHERE x.shift_id=s.id) AS tracked
  FROM shifts s JOIN locations l ON l.id=s.location_id JOIN shift_members m ON m.shift_id=s.id JOIN staff w ON w.id=m.staff_id
  LEFT JOIN staff_profiles p ON p.staff_id=w.id LEFT JOIN shift_attendance a ON a.shift_id=s.id AND a.staff_id=m.staff_id
  WHERE s.status<>'cancelled' AND s.business_date BETWEEN $1::date AND $2::date AND ($3::uuid IS NULL OR s.location_id=$3) AND ($4::uuid IS NULL OR m.staff_id=$4)
  ORDER BY s.business_date DESC, l.name, s.starts_at, name`;

/** present, on_duty, absent_not_closed, absent, not_yet. Shifts from before photo attendance count as present when they were opened. */
function presence(r: any): string {
  if (r.checkin_at) return r.checkout_at ? 'present' : r.auto_closed ? 'absent_not_closed' : 'on_duty';
  if (!r.tracked && ['open', 'closed'].includes(r.shift_status)) return 'present';
  return r.past ? 'absent' : 'not_yet';
}
const here = (status: string) => status === 'present' || status === 'on_duty';
const personOut = (r: any) => {
  const status = presence(r);
  return {
    staffId: r.staff_id, name: r.name, employeeCode: r.employee_code, status, startsAt: r.starts_at, endsAt: r.ends_at,
    checkinAt: r.checkin_at, checkoutAt: r.checkout_at, checkinPhotoId: r.checkin_photo, checkoutPhotoId: r.checkout_photo,
    workedMinutes: minutes(r.checkin_at, r.checkout_at), approvedMinutes: r.approved_minutes, extraMinutes: r.extra_minutes, closedByOther: r.closed_by_other,
  };
};

/** Money and books of sales, grouped by [by]. Money is what was paid; free offer items count as books given out, apart. */
const SOLD = (by: string, where: string) => `SELECT ${by}, count(*)::int AS sales, sum(x.books)::int AS books, sum(x.free)::int AS free_books,
    sum(x.cash)::bigint AS cash, sum(x.upi)::bigint AS upi, sum(x.offline)::bigint AS offline FROM (
    SELECT s.*, ${IST('s.created_at')}::text AS day,
      (SELECT coalesce(sum(quantity),0) FROM sale_lines WHERE sale_id=s.id) AS books, (SELECT coalesce(sum(quantity),0) FROM sale_offer_lines WHERE sale_id=s.id) AS free,
      (SELECT coalesce(sum(amount_paise),0) FROM sale_payments WHERE sale_id=s.id AND method='cash') AS cash,
      (SELECT coalesce(sum(amount_paise),0) FROM sale_payments WHERE sale_id=s.id AND method<>'cash') AS upi,
      (SELECT coalesce(sum(amount_paise),0) FROM sale_payments WHERE sale_id=s.id AND qr_code_id IS NOT NULL) AS offline
    FROM live_sales s WHERE ${IST('s.created_at')} BETWEEN $1::date AND $2::date AND ${where}) x GROUP BY ${by}`;

const RETURNS = `SELECT r.location_id, ${IST('r.created_at')}::text AS day, sum(r.refund_paise)::bigint AS refund,
    sum((SELECT sum(quantity) FROM sale_return_lines WHERE return_id=r.id))::int AS books
  FROM sale_returns r WHERE ${IST('r.created_at')} BETWEEN $1::date AND $2::date AND ($3::uuid IS NULL OR r.location_id=$3) GROUP BY 1, 2`;

// ---------- incentive day by day ----------

/**
 * What each day added to the monthly incentive (credit above the threshold × rate), and the total until now.
 * A month that already has a payslip counts with the amount on the payslip.
 */
async function incentives(staffId: string | null) {
  const set = await payrollSettings();
  const rows = (await pool.query(`SELECT m.staff_id, s.business_date::text AS day, s.id AS shift_id, s.status, ia.sales_credit_paise AS credit,
      w.incentive_rate_bps AS rate, CASE WHEN a.staff_id IS NULL THEN NOT EXISTS(SELECT 1 FROM shift_attendance x WHERE x.shift_id=s.id) ELSE NOT a.auto_closed END AS present
    FROM shift_members m JOIN shifts s ON s.id=m.shift_id JOIN staff w ON w.id=m.staff_id
    LEFT JOIN incentive_allocations ia ON ia.shift_id=s.id AND ia.staff_id=m.staff_id LEFT JOIN shift_attendance a ON a.shift_id=s.id AND a.staff_id=m.staff_id
    WHERE s.status IN ('open','closed') AND ($1::uuid IS NULL OR m.staff_id=$1) ORDER BY s.business_date, s.starts_at`, [staffId])).rows;
  const slips = new Map<string, number>((await pool.query(`SELECT p.staff_id, to_char(r.month,'YYYY-MM') AS month, p.incentive_paise FROM payslips p JOIN payroll_runs r ON r.id=p.run_id
    WHERE $1::uuid IS NULL OR p.staff_id=$1`, [staffId])).rows.map((r: any) => [r.staff_id + r.month, num(r.incentive_paise)]));
  const live = new Map<string, bigint>();
  const threshold = BigInt(set.thresholdPaise);
  const people = new Map<string, { byDay: Map<string, { credit: number; incentive: number; month: number }>; months: Map<string, { credit: bigint; earned: bigint }>; total: number }>();
  for (const r of rows) {
    let credit = BigInt(r.credit ?? 0);
    if (r.status === 'open') {
      if (!r.present) continue;
      if (!live.has(r.shift_id)) { const m = (await pool.query(SHIFT_MONEY_SQL, [r.shift_id])).rows[0]; live.set(r.shift_id, (BigInt(m.cash) + BigInt(m.upi)) / BigInt(set.creditDivisor)); }
      credit = live.get(r.shift_id)!;
    }
    let p = people.get(r.staff_id);
    if (!p) people.set(r.staff_id, p = { byDay: new Map(), months: new Map(), total: 0 });
    const month = r.day.slice(0, 7), m = p.months.get(month) ?? { credit: 0n, earned: 0n };
    m.credit += credit;
    const earned = m.credit > threshold ? incentiveOf(m.credit - threshold, r.rate ?? set.defaultIncentiveBps) : 0n;
    const d = p.byDay.get(r.day) ?? { credit: 0, incentive: 0, month: 0 };
    d.month = Number(m.credit); d.credit += Number(credit); d.incentive += Number(earned - m.earned);
    m.earned = earned;
    p.byDay.set(r.day, d); p.months.set(month, m);
  }
  for (const [id, p] of people) p.total = [...p.months].reduce((t, [month, m]) => t + (slips.get(id + month) ?? Number(m.earned)), 0);
  return { people, thresholdPaise: set.thresholdPaise, creditDivisor: set.creditDivisor, defaultRateBps: set.defaultIncentiveBps };
}

async function staffReport(id: string, q: any) {
  const { from, to } = period(q);
  const w = (await pool.query(`SELECT w.id, w.username, w.role, w.active, w.employee_code, w.incentive_rate_bps, ${NAME} AS name, p.mobile, p.date_of_joining::text AS joined,
      (SELECT d.id FROM staff_documents d WHERE d.staff_id=w.id AND d.kind='photo' LIMIT 1) AS photo_id
    FROM staff w LEFT JOIN staff_profiles p ON p.staff_id=w.id WHERE w.id=$1`, [id])).rows[0];
  if (!w) throw new NotFoundException('Unknown employee');
  const shifts = (await pool.query(PEOPLE, [from, to, null, id])).rows;
  const sold = (await pool.query(SOLD('day', 's.seller_id=$3'), [from, to, id])).rows;
  const inc = await incentives(id), mine = inc.people.get(id);
  const books = (await pool.query(`SELECT l.book_id AS "bookId", b.title, b.language, sum(l.quantity)::int AS quantity, sum(l.quantity::bigint*l.price_paise)::bigint AS paise
    FROM live_sales s JOIN sale_lines l ON l.sale_id=s.id JOIN books b ON b.id=l.book_id
    WHERE s.seller_id=$3 AND ${IST('s.created_at')} BETWEEN $1::date AND $2::date GROUP BY 1,2,3 ORDER BY quantity DESC, b.title`, [from, to, id])).rows.map((r: any) => ({ ...r, paise: num(r.paise) }));
  // Every title of every day with its price; free items have price 0. Discounts are per bill, so they are apart.
  const titles = (await pool.query(`SELECT x.day, x.book_id AS "bookId", b.title, b.language, x.price::int AS "pricePaise", x.free, sum(x.quantity)::int AS quantity, sum(x.quantity::bigint*x.price)::bigint AS paise FROM (
      SELECT ${IST('s.created_at')}::text AS day, l.book_id, l.price_paise AS price, l.quantity, false AS free FROM live_sales s JOIN sale_lines l ON l.sale_id=s.id WHERE s.seller_id=$3 AND ${IST('s.created_at')} BETWEEN $1::date AND $2::date
      UNION ALL SELECT ${IST('s.created_at')}::text, l.book_id, 0, l.quantity, true FROM live_sales s JOIN sale_offer_lines l ON l.sale_id=s.id WHERE s.seller_id=$3 AND ${IST('s.created_at')} BETWEEN $1::date AND $2::date) x
    JOIN books b ON b.id=x.book_id GROUP BY 1,2,3,4,5,6 ORDER BY x.free, b.title, b.language, 5`, [from, to, id])).rows;
  const discounts = (await pool.query(`SELECT ${IST('s.created_at')}::text AS day, sum(s.discount_paise)::bigint AS paise FROM live_sales s WHERE s.seller_id=$3 AND ${IST('s.created_at')} BETWEEN $1::date AND $2::date GROUP BY 1`, [from, to, id])).rows;
  // What the whole stall sold in each of this person's shifts (less refunds): their share is this divided by the credit divisor.
  const team = new Map<string, number>((await pool.query(`SELECT x.id, (SELECT coalesce(sum(p.amount_paise),0) FROM sale_payments p JOIN live_sales s ON s.id=p.sale_id WHERE s.shift_id=x.id)
      - (SELECT coalesce(sum(r.refund_paise),0) FROM sale_returns r WHERE r.shift_id=x.id) AS paise FROM unnest($1::uuid[]) AS x(id)`, [shifts.map((s: any) => s.shift_id)])).rows.map((r: any) => [r.id, num(r.paise)]));
  // The single bills only for a short period, so they can be printed at the end of a day.
  const bills = (Date.parse(to) - Date.parse(from)) / 86400000 > 6 ? null : (await pool.query(`SELECT s.id, s.receipt_no AS "receiptNo", s.created_at AS at, s.payment_method AS method, l.name AS "locationName",
      (SELECT coalesce(sum(amount_paise),0)::bigint FROM sale_payments WHERE sale_id=s.id) AS paise,
      (SELECT json_agg(json_build_object('title',title_snapshot,'quantity',quantity,'pricePaise',price_paise)) FROM sale_lines WHERE sale_id=s.id) AS lines
    FROM live_sales s JOIN locations l ON l.id=s.location_id WHERE s.seller_id=$3 AND ${IST('s.created_at')} BETWEEN $1::date AND $2::date ORDER BY s.created_at`, [from, to, id])).rows
    .map((r: any) => ({ ...r, receiptNo: num(r.receiptNo), paise: num(r.paise), lines: r.lines ?? [] }));

  // One day on its own: every title at the stall where it was sold (a person can work at two stalls in a day).
  const stalls = from !== to ? null : (await pool.query(`SELECT l.id AS "locationId", l.name AS "locationName", count(*)::int AS sales, sum(s.discount_paise)::bigint AS discount,
      sum((SELECT coalesce(sum(amount_paise),0) FROM sale_payments WHERE sale_id=s.id))::bigint AS paid
    FROM live_sales s JOIN locations l ON l.id=s.location_id WHERE s.seller_id=$2 AND ${IST('s.created_at')}=$1::date GROUP BY 1,2 ORDER BY 2`, [from, id])).rows
    .map((r: any) => ({ locationId: r.locationId, locationName: r.locationName, sales: r.sales, discountPaise: num(r.discount), salesPaise: num(r.paid), books: 0, titles: [] as any[] }));
  if (stalls?.length) for (const { location_id, ...r } of (await pool.query(`SELECT x.location_id, x.book_id AS "bookId", b.title, b.language, x.price::int AS "pricePaise", x.free, sum(x.quantity)::int AS quantity, sum(x.quantity::bigint*x.price)::bigint AS paise FROM (
      SELECT s.location_id, l.book_id, l.price_paise AS price, l.quantity, false AS free FROM live_sales s JOIN sale_lines l ON l.sale_id=s.id WHERE s.seller_id=$2 AND ${IST('s.created_at')}=$1::date
      UNION ALL SELECT s.location_id, l.book_id, 0, l.quantity, true FROM live_sales s JOIN sale_offer_lines l ON l.sale_id=s.id WHERE s.seller_id=$2 AND ${IST('s.created_at')}=$1::date) x
    JOIN books b ON b.id=x.book_id GROUP BY 1,2,3,4,5,6 ORDER BY x.free, quantity DESC, b.title, 5`, [from, id])).rows) {
    const s = stalls.find((x: any) => x.locationId === location_id)!;
    s.titles.push({ ...r, paise: num(r.paise) }); s.books += r.quantity;
  }

  const days = new Map<string, any>();
  const at = (d: string) => {
    if (!days.has(d)) days.set(d, { day: d, shifts: [], present: false, absent: false, workedMinutes: 0, extraMinutes: 0, sales: 0, books: 0, salesPaise: 0, discountPaise: 0, titles: [], teamPaise: 0, creditPaise: 0, monthCreditPaise: 0, incentivePaise: 0 });
    return days.get(d);
  };
  for (const s of shifts) {
    const d = at(s.day), p = personOut(s);
    const teamPaise = team.get(s.shift_id) ?? 0;
    d.shifts.push({ ...p, locationId: s.location_id, locationName: s.location_name, teamPaise });
    d.teamPaise += teamPaise;
    d.present ||= here(p.status); d.absent ||= p.status.startsWith('absent');
    d.workedMinutes += p.workedMinutes; d.extraMinutes += p.extraMinutes;
  }
  for (const s of sold) Object.assign(at(s.day), { sales: s.sales, books: num(s.books) + num(s.free_books), salesPaise: num(s.cash) + num(s.upi) });
  for (const [d, x] of mine?.byDay ?? []) if (d >= from && d <= to) Object.assign(at(d), { creditPaise: x.credit, monthCreditPaise: x.month, incentivePaise: x.incentive });
  for (const { day: d, ...t } of titles) at(d).titles.push({ ...t, paise: num(t.paise) });
  for (const x of discounts) at(x.day).discountPaise = num(x.paise);
  // Days without a shift are in the list too, so the graph shows the real gaps.
  const last = new Date(Date.now() + 19800000).toISOString().slice(0, 10);
  for (let t = Date.parse(from); t <= Date.parse(to); t += 864e5) { const d = new Date(t).toISOString().slice(0, 10); if (d <= last) at(d); }
  const list = [...days.values()].sort((x, y) => y.day.localeCompare(x.day));
  for (const d of list) d.absent = d.absent && !d.present;
  const sum = (k: string) => list.reduce((t, d) => t + d[k], 0);
  return {
    from, to,
    staff: { id: w.id, name: w.name, username: w.username, role: w.role, active: w.active, employeeCode: w.employee_code, mobile: w.mobile, dateOfJoining: w.joined, photoId: w.photo_id },
    totals: { daysPresent: list.filter(d => d.present).length, daysAbsent: list.filter(d => d.absent).length, workedMinutes: sum('workedMinutes'), extraMinutes: sum('extraMinutes'),
      sales: sum('sales'), books: sum('books'), salesPaise: sum('salesPaise'), discountPaise: sum('discountPaise'), teamPaise: sum('teamPaise'), creditPaise: sum('creditPaise'), incentivePaise: sum('incentivePaise'), incentiveTillNowPaise: mine?.total ?? 0 },
    thresholdPaise: inc.thresholdPaise, creditDivisor: inc.creditDivisor, rateBps: w.incentive_rate_bps ?? inc.defaultRateBps, days: list, books, bills, stalls,
  };
}

@Controller()
export class ReportsApi {
  /** Per day and stall: people with times and photos, sales, books given and left, the cash count. With a stall and one day also per book. */
  @Get('reports/stall-days')
  async stallDays(@Headers('authorization') h: string, @Query() q: any) {
    reader(await auth(h));
    const { from, to } = period(q), loc = optId(q.locationId), args = [from, to, loc];
    const rows = new Map<string, any>();
    const names = new Map<string, any>((await pool.query("SELECT id, name, active FROM locations WHERE kind='stall' AND ($1::uuid IS NULL OR id=$1)", [loc])).rows.map((l: any) => [l.id, l]));
    if (loc && !names.size) throw new NotFoundException('Unknown stall');
    const at = (d: string, l: string) => {
      const k = d + l;
      if (!rows.has(k)) rows.set(k, { day: d, locationId: l, locationName: names.get(l)?.name ?? '', people: [], sales: 0, booksSold: 0, freeBooks: 0, cashPaise: 0, upiPaise: 0, offlinePaise: 0, refundPaise: 0,
        booksReturned: 0, netPaise: 0, booksGiven: 0, booksTakenBack: 0, stockEnd: 0, closings: [] });
      return rows.get(k);
    };
    const people = (await pool.query(PEOPLE, [...args, null])).rows;
    const bySeller = new Map<string, any>((await pool.query(SOLD('day, location_id, seller_id', '($3::uuid IS NULL OR s.location_id=$3)'), args)).rows.map((r: any) => [r.day + r.location_id + r.seller_id, r]));
    const counted = new Set<string>();
    for (const r of people) {
      const k = r.day + r.location_id + r.staff_id, s = counted.has(k) ? null : bySeller.get(k); // two shifts on a day: the sales show once
      counted.add(k);
      at(r.day, r.location_id).people.push({ ...personOut(r), sales: s?.sales ?? 0, books: num(s?.books) + num(s?.free_books), salesPaise: num(s?.cash) + num(s?.upi) });
    }
    for (const s of bySeller.values()) {
      if (!names.has(s.location_id)) continue;
      const r = at(s.day, s.location_id);
      r.sales += s.sales; r.booksSold += num(s.books); r.freeBooks += num(s.free_books); r.cashPaise += num(s.cash); r.upiPaise += num(s.upi); r.offlinePaise += num(s.offline);
    }
    for (const x of (await pool.query(RETURNS, args)).rows) if (names.has(x.location_id)) Object.assign(at(x.day, x.location_id), { refundPaise: num(x.refund), booksReturned: x.books });
    // Books that came to the stall or left it, apart from selling: challans and changes by the admin.
    const moved = `m.kind IN ('dispatch','transfer_receipt','transit_restore','adjustment','count')`;
    for (const m of (await pool.query(`SELECT m.location_id, ${IST('m.created_at')}::text AS day, coalesce(sum(delta) FILTER (WHERE delta>0),0)::int AS given, coalesce(-sum(delta) FILTER (WHERE delta<0),0)::int AS back
        FROM inventory_movements m WHERE ${IST('m.created_at')} BETWEEN $1::date AND $2::date AND ($3::uuid IS NULL OR m.location_id=$3) AND ${moved} GROUP BY 1,2`, args)).rows)
      if (names.has(m.location_id)) Object.assign(at(m.day, m.location_id), { booksGiven: m.given, booksTakenBack: m.back });
    for (const k of (await pool.query(`SELECT s.location_id, s.business_date::text AS day, k.*, ${NAME} AS closed_by_name FROM shift_closings k JOIN shifts s ON s.id=k.shift_id LEFT JOIN staff w ON w.id=k.closed_by
        LEFT JOIN staff_profiles p ON p.staff_id=w.id WHERE s.business_date BETWEEN $1::date AND $2::date AND ($3::uuid IS NULL OR s.location_id=$3)`, args)).rows)
      at(k.day, k.location_id).closings.push({ expectedCashPaise: num(k.expected_cash_paise), countedCashPaise: num(k.counted_cash_paise), expectedUpiPaise: num(k.expected_upi_paise), declaredUpiPaise: num(k.declared_upi_paise),
        closedBy: k.auto_closed ? null : k.closed_by_name, autoClosed: k.auto_closed, notes: k.notes });
    // Stock at the end of a day = stock now minus everything that moved after it.
    const now = new Map<string, number>((await pool.query("SELECT s.location_id, sum(s.quantity)::int AS q FROM stock s WHERE $1::uuid IS NULL OR s.location_id=$1 GROUP BY 1", [loc])).rows.map((r: any) => [r.location_id, r.q]));
    const later = (await pool.query(`SELECT m.location_id, ${IST('m.created_at')}::text AS day, sum(delta)::int AS d FROM inventory_movements m
      WHERE m.created_at >= ($1::date::timestamp AT TIME ZONE 'Asia/Kolkata') AND ($2::uuid IS NULL OR m.location_id=$2) GROUP BY 1,2`, [nextDay(from), loc])).rows;
    // A stall that was switched off shows only the days on which it worked, not the day its stock was cleared.
    const days = [...rows.values()].filter(r => names.get(r.locationId)?.active || r.people.length || r.sales || r.booksReturned).sort((x, y) => y.day.localeCompare(x.day) || x.locationName.localeCompare(y.locationName));
    for (const r of days) {
      r.stockEnd = (now.get(r.locationId) ?? 0) - later.reduce((t: number, m: any) => t + (m.location_id === r.locationId && m.day > r.day ? m.d : 0), 0);
      r.netPaise = r.cashPaise + r.upiPaise - r.refundPaise;
    }
    const sum = (k: string) => days.reduce((t, d) => t + d[k], 0);
    const books = loc && from === to ? (await pool.query(`WITH mv AS (SELECT m.book_id, coalesce(sum(delta) FILTER (WHERE ${moved}),0)::int AS given, coalesce(-sum(delta) FILTER (WHERE NOT ${moved}),0)::int AS sold
          FROM inventory_movements m WHERE m.location_id=$2 AND ${IST('m.created_at')}=$1::date GROUP BY 1),
        la AS (SELECT m.book_id, sum(delta)::int AS d FROM inventory_movements m WHERE m.location_id=$2 AND ${IST('m.created_at')}>$1::date GROUP BY 1)
      SELECT b.id AS "bookId", b.title, b.language, coalesce(mv.given,0) AS given, coalesce(mv.sold,0) AS sold, (coalesce(st.quantity,0)-coalesce(la.d,0))::int AS left
      FROM books b LEFT JOIN mv ON mv.book_id=b.id LEFT JOIN la ON la.book_id=b.id LEFT JOIN stock st ON st.book_id=b.id AND st.location_id=$2
      WHERE coalesce(mv.given,0)<>0 OR coalesce(mv.sold,0)<>0 OR coalesce(st.quantity,0)-coalesce(la.d,0)<>0 ORDER BY sold DESC, b.title`, [from, loc])).rows : null;
    return { from, to, locationId: loc, days, books,
      totals: { sales: sum('sales'), booksSold: sum('booksSold'), freeBooks: sum('freeBooks'), cashPaise: sum('cashPaise'), upiPaise: sum('upiPaise'), offlinePaise: sum('offlinePaise'), refundPaise: sum('refundPaise'), netPaise: sum('netPaise'), booksGiven: sum('booksGiven') } };
  }

  /** Everybody's totals for a period. */
  @Get('reports/staff')
  async staff(@Headers('authorization') h: string, @Query() q: any) {
    reader(await auth(h));
    const { from, to } = period(q);
    const people = (await pool.query(PEOPLE, [from, to, null, null])).rows;
    const sold = new Map<string, any>((await pool.query(SOLD('seller_id', 'true'), [from, to])).rows.map((r: any) => [r.seller_id, r]));
    const inc = (await incentives(null)).people;
    const staff = (await pool.query(`SELECT w.id, w.username, w.role, w.active, w.employee_code, ${NAME} AS name, p.mobile FROM staff w LEFT JOIN staff_profiles p ON p.staff_id=w.id
      WHERE w.role IN ('seller','stall_manager') ORDER BY name`)).rows;
    const rows = staff.map((w: any) => {
      const mine = people.filter(r => r.staff_id === w.id).map(r => ({ day: r.day, ...personOut(r) }));
      const present = new Set(mine.filter(r => here(r.status)).map(r => r.day)), absent = new Set(mine.filter(r => r.status.startsWith('absent') && !present.has(r.day)).map(r => r.day));
      const s = sold.get(w.id), i = inc.get(w.id);
      return {
        staffId: w.id, name: w.name, username: w.username, role: w.role, active: w.active, employeeCode: w.employee_code, mobile: w.mobile,
        daysPresent: present.size, daysAbsent: absent.size, workedMinutes: mine.reduce((t, r) => t + r.workedMinutes, 0), extraMinutes: mine.reduce((t, r) => t + r.extraMinutes, 0),
        sales: s?.sales ?? 0, books: num(s?.books) + num(s?.free_books), salesPaise: num(s?.cash) + num(s?.upi),
        incentivePaise: [...(i?.byDay ?? [])].reduce((t, [d, x]) => t + (d >= from && d <= to ? x.incentive : 0), 0), incentiveTillNowPaise: i?.total ?? 0,
      };
    }).filter((r: any) => r.active || r.sales || r.daysPresent || r.daysAbsent);
    return { from, to, rows };
  }

  @Get('reports/staff/:id')
  async one(@Headers('authorization') h: string, @Param('id') raw: string, @Query() q: any) {
    reader(await auth(h));
    return staffReport(uuid(raw), q);
  }

  /** The same report for the person who is logged in (their day's sales to print, or a longer period). */
  @Get('me/report')
  async mine(@Headers('authorization') h: string, @Query() q: any) { return staffReport((await auth(h)).id, q); }

  /** Every title: sold in the period (at one stall or everywhere) and what is in stock now. */
  @Get('reports/books')
  async books(@Headers('authorization') h: string, @Query() q: any) {
    reader(await auth(h));
    const { from, to } = period(q), loc = optId(q.locationId);
    const rows = (await pool.query(`WITH sold AS (SELECT l.book_id, sum(l.quantity)::int AS q, sum(l.quantity::bigint*l.price_paise)::bigint AS paise FROM live_sales s JOIN sale_lines l ON l.sale_id=s.id
          WHERE ${IST('s.created_at')} BETWEEN $1::date AND $2::date AND ($3::uuid IS NULL OR s.location_id=$3) GROUP BY 1),
        free AS (SELECT l.book_id, sum(l.quantity)::int AS q FROM live_sales s JOIN sale_offer_lines l ON l.sale_id=s.id
          WHERE ${IST('s.created_at')} BETWEEN $1::date AND $2::date AND ($3::uuid IS NULL OR s.location_id=$3) GROUP BY 1),
        st AS (SELECT s.book_id, sum(s.quantity) FILTER (WHERE l.kind='godown')::int AS godown, sum(s.quantity) FILTER (WHERE l.kind='stall' AND ($3::uuid IS NULL OR l.id=$3))::int AS stall
          FROM stock s JOIN locations l ON l.id=s.location_id WHERE l.active GROUP BY 1)
      SELECT b.id AS "bookId", b.sku, b.title, b.language, b.active, coalesce(sold.q,0) AS sold, coalesce(free.q,0) AS free, coalesce(sold.paise,0) AS "salesPaise",
        coalesce(st.godown,0) AS "godownQty", coalesce(st.stall,0) AS "stallQty"
      FROM books b LEFT JOIN sold ON sold.book_id=b.id LEFT JOIN free ON free.book_id=b.id LEFT JOIN st ON st.book_id=b.id
      WHERE b.active OR sold.q>0 OR free.q>0 OR st.godown>0 OR st.stall>0 ORDER BY sold DESC, b.title, b.language`, [from, to, loc])).rows.map((r: any) => ({ ...r, salesPaise: num(r.salesPaise) }));
    const sum = (k: string) => rows.reduce((t: number, r: any) => t + r[k], 0);
    return { from, to, locationId: loc, rows, totals: { sold: sum('sold'), free: sum('free'), salesPaise: sum('salesPaise'), godownQty: sum('godownQty'), stallQty: sum('stallQty') } };
  }
}
