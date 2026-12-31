// Monthly salary + incentive (Phase 21).
//
//   Credit     every present member of a shift is credited (shift sales ÷ credit_divisor), default ÷ 2, whatever
//              the team size: 2 people sell ₹10,000 → each ₹5,000; 5 people sell ₹10,000 → each still ₹5,000.
//              Written per shift to incentive_allocations.sales_credit_paise when the shift closes.
//   Month      credits of the calendar month (shift business date, IST) add up.
//   Incentive  only the part above the threshold (default ₹1,50,000) counts, at the employee's rate (default 15%):
//              ₹1,60,000 credit → 15% of ₹10,000 = ₹1,500. Below the threshold there is no incentive.
//   Salary     fixed per employee (default ₹15,000); payslip total = salary + incentive.
//   Payslips   generated automatically once the month is over and all its shifts are closed (normally just after
//              midnight on the 1st), or by the admin. Regenerating keeps payslips already marked paid.
import { Body, Controller, Get, Post, Headers, Param, Query, BadRequestException, ConflictException, ForbiddenException, NotFoundException } from '@nestjs/common';
import { pool, auth, admin, uuid, operation, num } from './core';
import { salaryPaid } from './notifications';
import type { Actor, PoolClient } from './core';
import { SHIFT_MONEY_SQL } from './shared';

type Q = { query: (sql: string, params?: any[]) => Promise<any> };
const IST_MONTH = "to_char(now() AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM')";

function monthParam(v: any, fallback: string): string {
  if (v === undefined || v === null || v === '') return fallback;
  if (typeof v !== 'string' || !/^\d{4}-(0[1-9]|1[0-2])$/.test(v)) throw new BadRequestException('Month must be YYYY-MM');
  return v;
}
function paise(v: any, max: number, label: string): number {
  if (!Number.isSafeInteger(v) || v < 0 || v > max) throw new BadRequestException(`Invalid ${label}`);
  return v;
}
function bps(v: any, label: string): number {
  if (!Number.isInteger(v) || v < 0 || v > 10000) throw new BadRequestException(`Invalid ${label}`);
  return v;
}
const reader = (a: Actor) => { if (!['super_admin', 'auditor'].includes(a.role)) throw new ForbiddenException(); };
const currentMonth = async (q: Q = pool): Promise<string> => (await q.query(`SELECT ${IST_MONTH} AS m`)).rows[0].m;
export const incentiveOf = (excess: bigint, rate: number) => (excess * BigInt(rate) + 5000n) / 10000n;

export async function payrollSettings(q: Q = pool) {
  const s = (await q.query('SELECT * FROM payroll_settings')).rows[0];
  return {
    defaultSalaryPaise: num(s.default_salary_paise), defaultIncentiveBps: s.default_incentive_bps,
    thresholdPaise: num(s.threshold_paise), creditDivisor: s.credit_divisor, updatedAt: s.updated_at,
  };
}

/**
 * One employee's month: credit shift by shift (closed shifts as allocated; open shifts estimated live),
 * threshold progress and the incentive it earns. closedOnly is used when generating payslips.
 */
export async function monthSummary(q: Q, staffId: string, month: string, closedOnly = false) {
  const set = await payrollSettings(q);
  const w = (await q.query(
    `SELECT s.id, s.role, s.active, s.employee_code, s.monthly_salary_paise, s.incentive_rate_bps,
            COALESCE(p.full_name, s.display_name, s.username) AS name
       FROM staff s LEFT JOIN staff_profiles p ON p.staff_id = s.id WHERE s.id = $1`, [staffId])).rows[0];
  if (!w) throw new NotFoundException('Unknown employee');
  const shifts = (await q.query(
    `SELECT sh.id, to_char(sh.business_date, 'YYYY-MM-DD') AS day, sh.status, l.name AS location_name,
            ia.sales_credit_paise, sa.checkin_at, COALESCE(sa.auto_closed, false) AS auto_closed,
            EXISTS(SELECT 1 FROM shift_attendance x WHERE x.shift_id = sh.id) AS tracked
       FROM shift_members m
       JOIN shifts sh ON sh.id = m.shift_id
       JOIN locations l ON l.id = sh.location_id
       LEFT JOIN incentive_allocations ia ON ia.shift_id = m.shift_id AND ia.staff_id = m.staff_id
       LEFT JOIN shift_attendance sa ON sa.shift_id = m.shift_id AND sa.staff_id = m.staff_id
      WHERE m.staff_id = $1 AND sh.status IN ('open', 'closed')
        AND sh.business_date >= to_date($2, 'YYYY-MM') AND sh.business_date < to_date($2, 'YYYY-MM') + interval '1 month'
      ORDER BY sh.starts_at`, [staffId, month])).rows;

  const lines: any[] = [];
  let credit = 0n, pending = 0n;
  const days = new Set<string>();
  for (const s of shifts) {
    const present = s.checkin_at ? !s.auto_closed : !s.tracked;
    let c = 0n, live = false;
    if (s.status === 'closed') c = BigInt(s.sales_credit_paise ?? 0);
    else if (!closedOnly && present) {
      const p = (await q.query(SHIFT_MONEY_SQL, [s.id])).rows[0];
      c = (BigInt(p.cash) + BigInt(p.upi)) / BigInt(set.creditDivisor);
      live = true;
    } else continue;
    if (live) pending += c; else credit += c;
    if (present) days.add(s.day);
    lines.push({ shiftId: s.id, day: s.day, locationName: s.location_name, creditPaise: Number(c), present, live });
  }
  const salary = w.monthly_salary_paise == null ? set.defaultSalaryPaise : num(w.monthly_salary_paise);
  const rate = w.incentive_rate_bps ?? set.defaultIncentiveBps;
  const all = credit + pending, threshold = BigInt(set.thresholdPaise);
  const excess = all > threshold ? all - threshold : 0n;
  const incentive = incentiveOf(excess, rate);
  return {
    staffId: w.id, name: w.name, role: w.role, active: w.active, employeeCode: w.employee_code, month,
    salaryPaise: salary, salaryCustom: w.monthly_salary_paise != null,
    rateBps: rate, rateCustom: w.incentive_rate_bps != null,
    creditPaise: Number(all), closedCreditPaise: Number(credit), liveCreditPaise: Number(pending),
    thresholdPaise: set.thresholdPaise, creditDivisor: set.creditDivisor,
    toThresholdPaise: Number(all >= threshold ? 0n : threshold - all),
    excessPaise: Number(excess), incentivePaise: Number(incentive), totalPaise: salary + Number(incentive),
    eligible: all > threshold,
    shiftsPresent: lines.filter(l => l.present).length, daysPresent: days.size,
    shifts: lines,
  };
}

async function payslipFor(q: Q, staffId: string, month: string) {
  const r = (await q.query(
    `SELECT p.*, r.generated_at, r.generated_by FROM payslips p JOIN payroll_runs r ON r.id = p.run_id
      WHERE p.staff_id = $1 AND r.month = to_date($2, 'YYYY-MM')`, [staffId, month])).rows[0];
  return r ? slipJson(r) : null;
}
function slipJson(r: any) {
  return {
    salaryPaise: num(r.salary_paise), creditPaise: num(r.credit_paise), thresholdPaise: num(r.threshold_paise),
    rateBps: r.rate_bps, excessPaise: num(r.excess_paise), incentivePaise: num(r.incentive_paise), totalPaise: num(r.total_paise),
    shiftsPresent: r.shifts_present, daysPresent: r.days_present, paidAt: r.paid_at, generatedAt: r.generated_at, auto: r.generated_by == null,
  };
}

/** Who gets a payslip: active sellers / stall managers, plus anyone credited in that month. */
async function payrollStaff(q: Q, month: string): Promise<string[]> {
  return (await q.query(
    `SELECT s.id FROM staff s LEFT JOIN staff_profiles p ON p.staff_id = s.id
      WHERE s.role <> 'super_admin' AND ((s.active AND s.role IN ('seller', 'stall_manager')) OR EXISTS(
            SELECT 1 FROM incentive_allocations ia JOIN shifts sh ON sh.id = ia.shift_id
             WHERE ia.staff_id = s.id AND ia.sales_credit_paise > 0
               AND sh.business_date >= to_date($1, 'YYYY-MM') AND sh.business_date < to_date($1, 'YYYY-MM') + interval '1 month'))
      ORDER BY lower(COALESCE(p.full_name, s.display_name, s.username))`, [month])).rows.map((r: any) => r.id);
}

/** Create or refresh the month's payslips. Paid payslips are kept as they are. */
export async function generatePayroll(c: PoolClient, month: string, by: string | null) {
  if (month >= await currentMonth(c)) throw new ConflictException('Payslips can be generated only after the month is over');
  if ((await c.query(
    `SELECT 1 FROM shifts WHERE status = 'open' AND business_date >= to_date($1, 'YYYY-MM') AND business_date < to_date($1, 'YYYY-MM') + interval '1 month'`, [month])).rowCount)
    throw new ConflictException('Close all shifts of this month first');
  const set = await payrollSettings(c);
  const run = (await c.query(
    `INSERT INTO payroll_runs(month, threshold_paise, credit_divisor, generated_by) VALUES(to_date($1, 'YYYY-MM'), $2, $3, $4)
     ON CONFLICT (month) DO UPDATE SET threshold_paise = EXCLUDED.threshold_paise, credit_divisor = EXCLUDED.credit_divisor,
       generated_at = now(), generated_by = EXCLUDED.generated_by
     RETURNING id`, [month, set.thresholdPaise, set.creditDivisor, by])).rows[0];
  await c.query('DELETE FROM payslips WHERE run_id = $1 AND paid_at IS NULL', [run.id]);
  let count = 0;
  for (const id of await payrollStaff(c, month)) {
    const m = await monthSummary(c, id, month, true);
    const r = await c.query(
      `INSERT INTO payslips(run_id, staff_id, salary_paise, credit_paise, threshold_paise, rate_bps, excess_paise, incentive_paise, total_paise, shifts_present, days_present)
       VALUES($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11) ON CONFLICT DO NOTHING`,
      [run.id, id, m.salaryPaise, m.creditPaise, m.thresholdPaise, m.rateBps, m.excessPaise, m.incentivePaise, m.totalPaise, m.shiftsPresent, m.daysPresent]);
    count += r.rowCount ?? 0;
  }
  return { runId: run.id, month, payslips: count };
}

/** Generate last month's payslips once its shifts are all closed (they auto-close at 23:59 on the last day). */
export async function autoPayroll(): Promise<boolean> {
  const c = await pool.connect();
  try {
    const prev = (await c.query(`SELECT to_char((now() AT TIME ZONE 'Asia/Kolkata') - interval '1 month', 'YYYY-MM') AS m`)).rows[0].m;
    if ((await c.query("SELECT 1 FROM payroll_runs WHERE month = to_date($1, 'YYYY-MM')", [prev])).rowCount) return false;
    await c.query('BEGIN');
    await c.query('SELECT pg_advisory_xact_lock(hashtext($1))', ['payroll:' + prev]);
    if ((await c.query("SELECT 1 FROM payroll_runs WHERE month = to_date($1, 'YYYY-MM')", [prev])).rowCount) { await c.query('ROLLBACK'); return false; }
    try { await generatePayroll(c, prev, null); } catch (e) { await c.query('ROLLBACK'); if (e instanceof ConflictException) return false; throw e; }
    await c.query('COMMIT');
    return true;
  } finally {
    c.release();
  }
}

let timer: NodeJS.Timeout | null = null;
export function startPayrollScheduler() {
  if (timer || process.env.ATTENDANCE_SWEEP === 'off') return;
  const tick = () => { autoPayroll().catch(e => console.error('auto payroll failed', e)); };
  timer = setInterval(tick, 10 * 60_000);
  timer.unref();
  setTimeout(tick, 30_000).unref();
}

@Controller()
export class PayrollApi {
  @Get('payroll/settings')
  async settings(@Headers('authorization') h: string) {
    reader(await auth(h));
    return payrollSettings();
  }

  /** Admin: defaults for everyone (salary, incentive %), the monthly threshold and the shift credit divisor. */
  @Post('payroll/settings')
  async saveSettings(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h); admin(a);
    return operation(a, b, 'payrollSettings', async (c, id) => {
      const cur = await payrollSettings(c);
      const salary = b.defaultSalaryPaise === undefined ? cur.defaultSalaryPaise : paise(b.defaultSalaryPaise, 100_000_000, 'salary');
      const rate = b.defaultIncentiveBps === undefined ? cur.defaultIncentiveBps : bps(b.defaultIncentiveBps, 'incentive %');
      const threshold = b.thresholdPaise === undefined ? cur.thresholdPaise : paise(b.thresholdPaise, 10_000_000_000, 'threshold');
      const divisor = b.creditDivisor === undefined ? cur.creditDivisor : b.creditDivisor;
      if (!Number.isInteger(divisor) || divisor < 1 || divisor > 20) throw new BadRequestException('Divisor must be 1 to 20');
      await c.query('UPDATE payroll_settings SET default_salary_paise=$1, default_incentive_bps=$2, threshold_paise=$3, credit_divisor=$4, updated_by=$5, updated_at=now()',
        [salary, rate, threshold, divisor, a.id]);
      return { id, ...(await payrollSettings(c)) };
    });
  }

  /** Admin: one employee's salary and incentive % (null = use the default). */
  @Post('staff/pay')
  async staffPay(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h); admin(a);
    const worker = uuid(b.staffId);
    return operation(a, b, 'staffPay', async (c, id) => {
      const cur = (await c.query("SELECT monthly_salary_paise, incentive_rate_bps FROM staff WHERE id=$1 AND role<>'super_admin'", [worker])).rows[0];
      if (!cur) throw new BadRequestException('Invalid employee');
      const salary = b.monthlySalaryPaise === undefined ? cur.monthly_salary_paise : b.monthlySalaryPaise === null ? null : paise(b.monthlySalaryPaise, 100_000_000, 'salary');
      const rate = b.incentiveRateBps === undefined ? cur.incentive_rate_bps : b.incentiveRateBps === null ? null : bps(b.incentiveRateBps, 'incentive %');
      await c.query('UPDATE staff SET monthly_salary_paise=$2, incentive_rate_bps=$3 WHERE id=$1', [worker, salary, rate]);
      return { id, staffId: worker, monthlySalaryPaise: salary == null ? null : num(salary), incentiveRateBps: rate };
    });
  }

  /** The signed-in employee's month: credit so far, how far to the threshold, incentive, salary, payslip. */
  @Get('payroll/me')
  async me(@Headers('authorization') h: string, @Query() q: any) {
    const a = await auth(h);
    const month = monthParam(q.month, await currentMonth());
    return { ...(await monthSummary(pool, a.id, month)), payslip: await payslipFor(pool, a.id, month) };
  }

  @Get('payroll/staff/:id')
  async staffMonth(@Headers('authorization') h: string, @Param('id') idParam: string, @Query() q: any) {
    reader(await auth(h));
    const id = uuid(idParam);
    const month = monthParam(q.month, await currentMonth());
    return { ...(await monthSummary(pool, id, month)), payslip: await payslipFor(pool, id, month) };
  }

  /** Admin / auditor: everyone's month. After generation the payslips; before, a live preview. */
  @Get('payroll')
  async list(@Headers('authorization') h: string, @Query() q: any) {
    reader(await auth(h));
    const now = await currentMonth();
    const month = monthParam(q.month, now);
    const run = (await pool.query("SELECT * FROM payroll_runs WHERE month = to_date($1, 'YYYY-MM')", [month])).rows[0];
    const rows: any[] = [];
    if (run) {
      const slips = (await pool.query(
        `SELECT p.*, s.role, s.employee_code, COALESCE(pr.full_name, s.display_name, s.username) AS name,
                s.monthly_salary_paise IS NOT NULL AS salary_custom, s.incentive_rate_bps IS NOT NULL AS rate_custom
           FROM payslips p JOIN staff s ON s.id = p.staff_id LEFT JOIN staff_profiles pr ON pr.staff_id = s.id
          WHERE p.run_id = $1 ORDER BY lower(COALESCE(pr.full_name, s.display_name, s.username))`, [run.id])).rows;
      for (const r of slips) rows.push({
        staffId: r.staff_id, name: r.name, role: r.role, employeeCode: r.employee_code,
        salaryCustom: r.salary_custom, rateCustom: r.rate_custom, eligible: num(r.excess_paise) > 0, ...slipJson({ ...r, generated_at: run.generated_at, generated_by: run.generated_by }),
      });
    } else {
      for (const id of await payrollStaff(pool, month)) {
        const m = await monthSummary(pool, id, month);
        const { shifts, ...rest } = m;
        rows.push({ ...rest, paidAt: null });
      }
    }
    const sum = (k: string) => rows.reduce((t, r) => t + (r[k] ?? 0), 0);
    return {
      month, currentMonth: now, canGenerate: month < now,
      generated: run ? { at: run.generated_at, auto: run.generated_by == null } : null,
      settings: await payrollSettings(),
      totals: { salaryPaise: sum('salaryPaise'), incentivePaise: sum('incentivePaise'), totalPaise: sum('totalPaise'), creditPaise: sum('creditPaise'),
        eligible: rows.filter(r => r.eligible).length, paid: rows.filter(r => r.paidAt).length, staff: rows.length },
      rows,
    };
  }

  @Post('payroll/generate')
  async generate(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h); admin(a);
    const month = monthParam(b.month, '');
    if (!month) throw new BadRequestException('Month required');
    return operation(a, b, 'payrollGenerate', async (c, id) => ({ id, ...(await generatePayroll(c, month, a.id)) }));
  }

  /** Mark payslips paid (or unpaid with paid=false). Paid payslips are not changed by regeneration. */
  @Post('payroll/paid')
  async paid(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h); admin(a);
    const month = monthParam(b.month, '');
    if (!month || !Array.isArray(b.staffIds) || !b.staffIds.length || b.staffIds.length > 500) throw new BadRequestException();
    const ids = [...new Set<string>(b.staffIds.map(uuid))];
    const pay = b.paid !== false;
    return operation(a, b, 'payrollPaid', async (c, id) => {
      const run = (await c.query("SELECT id FROM payroll_runs WHERE month = to_date($1, 'YYYY-MM')", [month])).rows[0];
      if (!run) throw new ConflictException('Generate payslips first');
      const r = pay
        ? await c.query('UPDATE payslips SET paid_at=now(), paid_by=$3 WHERE run_id=$1 AND staff_id = ANY($2::uuid[]) AND paid_at IS NULL RETURNING staff_id', [run.id, ids, a.id])
        : await c.query('UPDATE payslips SET paid_at=NULL, paid_by=NULL WHERE run_id=$1 AND staff_id = ANY($2::uuid[])', [run.id, ids]);
      if (pay) await salaryPaid(c, a.id, r.rows.map(x => x.staff_id), month);
      return { id, updated: r.rowCount };
    });
  }
}
