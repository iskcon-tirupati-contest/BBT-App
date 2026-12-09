// Staff Directory profile (admin / auditor, read-only): attendance, stalls worked, incentives,
// personal sales and a day-by-day series for the performance graph. Shifts are not assigned here.
//
// "Attended" means the person was a member of a shift that was opened (status open/closed);
// "Not opened" means a past shift they were rostered on that never opened. Cancelled shifts are ignored.
import { Controller, Get, Headers, Param, Query, ForbiddenException, NotFoundException } from '@nestjs/common';
import { pool, auth, uuid, num } from './core';

const IST_TODAY = "(now() AT TIME ZONE 'Asia/Kolkata')::date";

@Controller()
export class StaffInsightsApi {
  @Get('staff/:id/history')
  async history(@Headers('authorization') h: string, @Param('id') idParam: string, @Query() q: any) {
    const a = await auth(h);
    if (!['super_admin', 'auditor'].includes(a.role)) throw new ForbiddenException();
    const id = uuid(idParam);
    const days = Math.min(365, Math.max(7, Number.parseInt(String(q.days ?? '30'), 10) || 30));

    const worker = (await pool.query(
      `SELECT s.id, s.username, s.role, s.active, s.employee_code, COALESCE(p.full_name, s.display_name, s.username) AS name,
              p.mobile, p.date_of_joining, s.incentive_rate_bps
         FROM staff s LEFT JOIN staff_profiles p ON p.staff_id = s.id WHERE s.id = $1`, [id])).rows[0];
    if (!worker) throw new NotFoundException('Unknown employee');

    const shifts = (await pool.query(
      `SELECT sh.id, to_char(sh.business_date, 'YYYY-MM-DD') AS day, sh.starts_at, sh.ends_at, sh.status,
              sh.location_id, l.name AS location_name,
              ia.incentive_paise, ia.sales_credit_paise, ia.approved_at,
              (sh.business_date < ${IST_TODAY} OR sh.ends_at < now()) AS past,
              sa.checkin_at, sa.checkout_at, COALESCE(sa.auto_closed, false) AS auto_closed,
              EXISTS(SELECT 1 FROM shift_attendance x WHERE x.shift_id = sh.id) AS tracked
         FROM shift_members m
         JOIN shifts sh ON sh.id = m.shift_id
         JOIN locations l ON l.id = sh.location_id
         LEFT JOIN incentive_allocations ia ON ia.shift_id = m.shift_id AND ia.staff_id = m.staff_id
         LEFT JOIN shift_attendance sa ON sa.shift_id = m.shift_id AND sa.staff_id = m.staff_id
        WHERE m.staff_id = $1 AND sh.status <> 'cancelled'
        ORDER BY sh.starts_at DESC`, [id])).rows;

    // With attendance, a shift counts only if this person opened it and it was not auto-closed;
    // older manager-run shifts (no attendance at all) count when the shift was opened.
    const attended = (s: any) => s.checkin_at ? !s.auto_closed : (!s.tracked && (s.status === 'open' || s.status === 'closed'));
    for (const s of shifts) s.attended = attended(s);
    const worked = shifts.filter(s => s.attended);
    const notOpened = shifts.filter(s => !s.attended && s.past);
    const upcoming = shifts.filter(s => !s.attended && !s.past && !s.checkin_at);
    let minutes = 0;
    for (const s of worked) if (s.checkin_at && s.checkout_at) minutes += Math.round((new Date(s.checkout_at).getTime() - new Date(s.checkin_at).getTime()) / 60000);
    const rostered = worked.length + notOpened.length;

    const stallMap = new Map<string, { locationId: string; name: string; shifts: number; lastDay: string }>();
    for (const s of worked) {
      const cur = stallMap.get(s.location_id) ?? { locationId: s.location_id, name: s.location_name, shifts: 0, lastDay: s.day };
      cur.shifts++;
      if (s.day > cur.lastDay) cur.lastDay = s.day;
      stallMap.set(s.location_id, cur);
    }

    let earned = 0, approved = 0, credit = 0;
    for (const s of worked) {
      const inc = num(s.incentive_paise);
      earned += inc;
      credit += num(s.sales_credit_paise);
      if (s.approved_at) approved += inc;
    }

    const sales = (await pool.query(
      `SELECT COUNT(*)::int AS n,
              COALESCE(SUM((SELECT SUM(quantity::bigint * price_paise) FROM sale_lines WHERE sale_id = s.id) - s.discount_paise), 0)::bigint AS paise,
              COALESCE(SUM((SELECT SUM(quantity) FROM sale_lines WHERE sale_id = s.id)), 0)::bigint AS books
         FROM live_sales s WHERE s.seller_id = $1`, [id])).rows[0];

    const daily = (await pool.query(
      `WITH d AS (SELECT generate_series(${IST_TODAY} - ($2::int - 1), ${IST_TODAY}, interval '1 day')::date AS day),
            sa AS (SELECT (s.created_at AT TIME ZONE 'Asia/Kolkata')::date AS day, COUNT(*) AS n,
                          SUM((SELECT SUM(quantity::bigint * price_paise) FROM sale_lines WHERE sale_id = s.id) - s.discount_paise) AS paise
                     FROM live_sales s
                    WHERE s.seller_id = $1 AND s.created_at >= ((${IST_TODAY} - ($2::int - 1))::timestamp AT TIME ZONE 'Asia/Kolkata')
                    GROUP BY 1),
            sh AS (SELECT sh.business_date AS day, COUNT(*) FILTER (WHERE sh.status IN ('open', 'closed')) AS worked,
                          SUM(ia.incentive_paise) AS inc
                     FROM shift_members m JOIN shifts sh ON sh.id = m.shift_id
                     LEFT JOIN incentive_allocations ia ON ia.shift_id = m.shift_id AND ia.staff_id = m.staff_id
                    WHERE m.staff_id = $1 AND sh.business_date >= ${IST_TODAY} - ($2::int - 1)
                    GROUP BY 1)
       SELECT to_char(d.day, 'YYYY-MM-DD') AS day, COALESCE(sa.paise, 0)::bigint AS sales_paise, COALESCE(sa.n, 0)::int AS sales,
              COALESCE(sh.worked, 0)::int AS shifts, COALESCE(sh.inc, 0)::bigint AS incentive_paise
         FROM d LEFT JOIN sa USING (day) LEFT JOIN sh USING (day) ORDER BY d.day`, [id, days])).rows;

    const shiftOut = (s: any) => ({
      shiftId: s.id, day: s.day, startsAt: s.starts_at, endsAt: s.ends_at, status: s.status,
      attended: s.attended, checkinAt: s.checkin_at, checkoutAt: s.checkout_at, autoClosed: s.auto_closed,
      locationId: s.location_id, locationName: s.location_name,
      incentivePaise: s.incentive_paise == null ? null : num(s.incentive_paise),
      approved: !!s.approved_at,
    });

    return {
      staff: {
        id: worker.id, name: worker.name, username: worker.username, role: worker.role, active: worker.active,
        employeeCode: worker.employee_code, mobile: worker.mobile,
        dateOfJoining: worker.date_of_joining ? new Date(worker.date_of_joining).toISOString().slice(0, 10) : null,
        incentiveRateBps: worker.incentive_rate_bps,
      },
      attendance: {
        daysWorked: new Set(worked.map(s => s.day)).size,
        shiftsAttended: worked.length,
        shiftsNotOpened: notOpened.length,
        upcomingShifts: upcoming.length,
        hoursWorked: Math.round(minutes / 6) / 10,
        attendancePct: rostered ? Math.round((worked.length * 1000) / rostered) / 10 : null,
        firstDay: worked.length ? worked[worked.length - 1].day : null,
        lastDay: worked.length ? worked[0].day : null,
      },
      incentives: { earnedPaise: earned, approvedPaise: approved, pendingPaise: earned - approved, salesCreditPaise: credit },
      sales: { count: sales.n, netPaise: num(sales.paise), books: num(sales.books) },
      stalls: [...stallMap.values()].sort((x, y) => y.shifts - x.shifts),
      daily: daily.map(d => ({ day: d.day, salesPaise: num(d.sales_paise), sales: d.sales, shifts: d.shifts, incentivePaise: num(d.incentive_paise) })),
      recentShifts: shifts.slice(0, 30).map(shiftOut),
      upcoming: upcoming.slice(-10).reverse().map(shiftOut),
    };
  }
}
