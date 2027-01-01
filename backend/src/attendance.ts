// Shift attendance: every member opens and closes their own shift with a live photo + GPS.
//
// Rules (server clock only, IST):
//   Open Shift   allowed from starts_at until just before ends_at. Not opened in that window = absent.
//   Close Shift  allowed from ends_at until 23:59 IST of the business date (staff may stay late).
//   23:59 IST    anyone still on duty is auto-closed and counted absent; a still-open stall shift is auto-closed
//                with counted cash/UPI 0, so it shows in the cash-mismatch report for the admin to follow up.
//   Present      opened and closed in time. Only present members share the shift's sales credit and incentive.
//   The first member to open also opens the stall shift (selling starts); the last member to close counts the
//   cash and closes the stall shift. If the previous shift at the stall is still open, the next one opens when
//   it closes.
//   GPS          must be a real fix (mock locations refused). Distance to the stall pin is still recorded.
//                Stall radius refusal is temporarily off, so Open/Close Shift works away from the stall.
import { Body, Controller, Get, Post, Headers, Param, Query, Res, BadRequestException, ConflictException, ForbiddenException, NotFoundException } from '@nestjs/common';
import { randomUUID } from 'node:crypto';
import { mkdirSync, writeFileSync, readFileSync, existsSync } from 'node:fs';
import { join } from 'node:path';
import { pool, auth, admin, uuid, money, operation, str, num } from './core';
import type { PoolClient } from './core';
import { SHIFT_MONEY_SQL } from './shared';
import { recordRestock } from './restock';
import { stallOpened, stallClosed } from './notifications';
import { approvedMinutes, extraMinutes } from './extensions';

const PHOTO_DIR = process.env.PHOTO_DIR || join(process.cwd(), 'uploads', 'attendance');
const MAX_PHOTO = 1_500_000;
/** End of the shift's business day: 23:59 IST. */
const DAY_END_SQL = "((s.business_date + time '23:59') AT TIME ZONE 'Asia/Kolkata')";

// ------------------------------------------------------------------ shared shift open / close

/** Open a scheduled shift: snapshot the incentive rule and member rates. Throws if no rule is configured. */
export async function openShiftTx(c: PoolClient, s: any) {
  const r = (await c.query('SELECT * FROM incentive_rules WHERE effective_from<=$1 ORDER BY effective_from DESC LIMIT 1', [s.business_date])).rows[0];
  if (!r) throw new ConflictException('Configure incentive rate first');
  if ((await c.query("SELECT 1 FROM shift_members m JOIN staff w ON w.id=m.staff_id WHERE m.shift_id=$1 AND (NOT w.active OR w.role NOT IN ('seller','stall_manager') OR NOT EXISTS(SELECT 1 FROM staff_locations x WHERE x.staff_id=w.id AND x.location_id=$2))", [s.id, s.location_id])).rowCount)
    throw new ConflictException('Invalid worker assignment');
  await c.query("INSERT INTO shift_member_rates(shift_id,staff_id,rate_bps) SELECT m.shift_id,m.staff_id,COALESCE(w.incentive_rate_bps,$2) FROM shift_members m JOIN staff w ON w.id=m.staff_id WHERE m.shift_id=$1 ON CONFLICT DO NOTHING", [s.id, r.rate_bps]);
  await c.query("UPDATE shifts SET status='open',opened_at=now(),incentive_rule_id=$2,rate_bps=$3 WHERE id=$1", [s.id, r.id, r.rate_bps]);
}

/**
 * Close an open shift: cash/UPI closing record, then sales credit for the members who count. Each one is credited
 * shift sales ÷ payroll_settings.credit_divisor (default 2) whatever the team size; incentive is worked out monthly
 * from the total credit (see payroll.ts), so the per-shift incentive_paise is 0.
 * When anyone used attendance on this shift, only present members count (opened, and not auto-closed);
 * members who never opened get a zero row. Without attendance (manager-run shift) every member counts.
 */
export async function closeShiftTx(c: PoolClient, s: any, closedBy: string | null, cashPaise: number, upiPaise: number, notes: string | null, auto = false) {
  if ((await c.query("SELECT 1 FROM razorpay_orders WHERE shift_id=$1 AND status='pending' AND expires_at>now()", [s.id])).rowCount && !auto)
    throw new ConflictException('Finish or cancel pending UPI payments first. An Online QR nobody paid ends by itself after 15 minutes');
  // Anyone still on duty when a person closes the stall is closed with them (they were there).
  if (!auto) await c.query('UPDATE shift_attendance SET checkout_at=now(), checkout_by=$2 WHERE shift_id=$1 AND checkout_at IS NULL AND NOT auto_closed', [s.id, closedBy]);
  const p = (await c.query(SHIFT_MONEY_SQL, [s.id])).rows[0];
  const expectedCash = BigInt(p.cash), expectedUpi = BigInt(p.upi), total = expectedCash + expectedUpi;
  const members = (await c.query(
    `SELECT m.staff_id, r.rate_bps, a.checkin_at IS NOT NULL AND NOT COALESCE(a.auto_closed,false) AS present
       FROM shift_members m
       LEFT JOIN shift_member_rates r USING(shift_id,staff_id)
       LEFT JOIN shift_attendance a USING(shift_id,staff_id)
      WHERE m.shift_id=$1 ORDER BY m.staff_id`, [s.id])).rows;
  if (!members.length) throw new ConflictException('No members');
  const tracked = ((await c.query('SELECT 1 FROM shift_attendance WHERE shift_id=$1 LIMIT 1', [s.id])).rowCount ?? 0) > 0;
  const earners = members.filter(m => !tracked || m.present);
  const divisor = BigInt((await c.query('SELECT credit_divisor FROM payroll_settings')).rows[0]?.credit_divisor ?? 2);
  const each = total / divisor;
  for (const m of members) {
    const credit = earners.includes(m) ? each : 0n;
    await c.query('INSERT INTO incentive_allocations(shift_id,staff_id,sales_credit_paise,incentive_paise,rate_bps) VALUES($1,$2,$3,0,$4)', [s.id, m.staff_id, credit.toString(), m.rate_bps ?? s.rate_bps ?? 0]);
  }
  await c.query('INSERT INTO shift_closings(shift_id,expected_cash_paise,expected_upi_paise,counted_cash_paise,declared_upi_paise,closed_by,notes,auto_closed) VALUES($1,$2,$3,$4,$5,$6,$7,$8)',
    [s.id, p.cash, p.upi, cashPaise, upiPaise, closedBy, notes, auto]);
  await c.query("UPDATE shifts SET status='closed',closed_at=now() WHERE id=$1", [s.id]);
  await recordRestock(c, s.id);
  await stallClosed(c, closedBy, s.id, auto);
  await openWaitingShift(c, s.location_id);
  return {
    totalPaise: total.toString(), incentivePaise: '0', creditEachPaise: each.toString(), earners: earners.length,
    cashDifferencePaise: (BigInt(cashPaise) - expectedCash).toString(), upiDifferencePaise: (BigInt(upiPaise) - expectedUpi).toString(),
  };
}

/** After a stall's shift closes, open the next one if someone has already checked in for it. */
async function openWaitingShift(c: PoolClient, locationId: string) {
  if ((await c.query("SELECT 1 FROM shifts WHERE location_id=$1 AND status='open'", [locationId])).rowCount) return;
  const next = (await c.query(
    `SELECT s.* FROM shifts s WHERE s.location_id=$1 AND s.status='scheduled' AND now() < ${DAY_END_SQL}
        AND EXISTS(SELECT 1 FROM shift_attendance a WHERE a.shift_id=s.id AND a.checkout_at IS NULL AND NOT a.auto_closed)
      ORDER BY s.starts_at LIMIT 1 FOR UPDATE`, [locationId])).rows[0];
  if (next) await openShiftTx(c, next).catch(() => undefined);
}

/** 23:59 IST sweep: close forgotten shifts and mark anyone still on duty as auto-closed (absent). */
export async function sweepAttendance(): Promise<{ attendance: number; shifts: number }> {
  const c = await pool.connect();
  try {
    await c.query('BEGIN');
    const att = await c.query(
      `UPDATE shift_attendance a SET auto_closed=true FROM shifts s
        WHERE s.id=a.shift_id AND a.checkout_at IS NULL AND NOT a.auto_closed AND now() >= ${DAY_END_SQL}`);
    const due = (await c.query(`SELECT s.* FROM shifts s WHERE s.status='open' AND now() >= ${DAY_END_SQL} FOR UPDATE`)).rows;
    for (const s of due) await closeShiftTx(c, s, null, 0, 0, 'Auto-closed at 23:59 IST: nobody closed this shift', true);
    await c.query('COMMIT');
    return { attendance: att.rowCount ?? 0, shifts: due.length };
  } catch (e) {
    await c.query('ROLLBACK');
    throw e;
  } finally {
    c.release();
  }
}

let sweeper: NodeJS.Timeout | null = null;
/** Run the sweep every minute (started from main.ts; tests call POST /attendance/sweep instead). */
export function startAttendanceSweeper() {
  if (sweeper || process.env.ATTENDANCE_SWEEP === 'off') return;
  sweeper = setInterval(() => { sweepAttendance().catch(e => console.error('attendance sweep failed', e)); }, 60_000);
  sweeper.unref();
}

// ------------------------------------------------------------------ helpers

function savePhoto(b64: any): string {
  if (typeof b64 !== 'string' || b64.length < 100) throw new BadRequestException('Photo required');
  const buf = Buffer.from(b64.replace(/^data:image\/jpeg;base64,/, ''), 'base64');
  if (buf.length > MAX_PHOTO) throw new BadRequestException('Photo too large');
  if (buf[0] !== 0xff || buf[1] !== 0xd8 || buf[2] !== 0xff) throw new BadRequestException('Photo must be a JPEG');
  mkdirSync(PHOTO_DIR, { recursive: true });
  const id = randomUUID();
  writeFileSync(join(PHOTO_DIR, id + '.jpg'), buf);
  return id;
}

type Fix = { lat: number; lng: number; accuracy: number | null; deviceTime: string | null };
function parseFix(b: any): Fix {
  if (b.mocked === true) throw new ForbiddenException('Fake GPS detected. Turn off mock location apps and try again.');
  const lat = Number(b.latitude), lng = Number(b.longitude);
  if (!Number.isFinite(lat) || !Number.isFinite(lng) || Math.abs(lat) > 90 || Math.abs(lng) > 180 || (lat === 0 && lng === 0))
    throw new BadRequestException('Location required: turn on GPS and try again');
  const acc = b.accuracyM === undefined || b.accuracyM === null ? null : Number(b.accuracyM);
  const t = typeof b.deviceTime === 'string' && Number.isFinite(Date.parse(b.deviceTime)) ? new Date(b.deviceTime).toISOString() : null;
  return { lat, lng, accuracy: acc !== null && Number.isFinite(acc) ? acc : null, deviceTime: t };
}

function metres(lat1: number, lng1: number, lat2: number, lng2: number) {
  const R = 6371000, rad = Math.PI / 180;
  const a = Math.sin((lat2 - lat1) * rad / 2) ** 2 + Math.cos(lat1 * rad) * Math.cos(lat2 * rad) * Math.sin((lng2 - lng1) * rad / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(a));
}

/** Distance to the stall pin (null if not pinned). Radius refusal is temporarily off. */
function checkFence(stall: any, fix: Fix): number | null {
  if (stall.latitude === null || stall.longitude === null) return null;
  return Math.round(metres(fix.lat, fix.lng, stall.latitude, stall.longitude));
}

const fmtTime = (iso: string) => new Date(iso).toLocaleTimeString('en-IN', { timeZone: 'Asia/Kolkata', hour: 'numeric', minute: '2-digit' });

// ------------------------------------------------------------------ API

@Controller()
export class AttendanceApi {
  /** My shifts for today (and an unfinished one from yesterday), with what I can do now. */
  @Get('attendance/me')
  async me(@Headers('authorization') h: string) {
    const a = await auth(h);
    const rows = (await pool.query(
      `SELECT s.id, s.location_id, l.name AS location_name, to_char(s.business_date,'YYYY-MM-DD') AS business_date, s.starts_at, s.ends_at, s.status,
              ${DAY_END_SQL} AS close_deadline, (l.latitude IS NOT NULL) AS pinned,
              a.checkin_at, a.checkout_at, a.auto_closed, ${approvedMinutes('m.staff_id')} AS approved_minutes, ${extraMinutes('m.staff_id')} AS extra_minutes,
              (SELECT json_build_object('minutes',e.minutes,'status',e.status,'note',e.note) FROM shift_extensions e WHERE e.shift_id=s.id AND e.staff_id=m.staff_id ORDER BY e.requested_at DESC LIMIT 1) AS extension,
              (SELECT COUNT(*) FROM shift_attendance o WHERE o.shift_id=s.id AND o.staff_id<>$1 AND o.checkout_at IS NULL AND NOT o.auto_closed)::int AS others_on_duty
         FROM shift_members m JOIN shifts s ON s.id=m.shift_id JOIN locations l ON l.id=s.location_id
         LEFT JOIN shift_attendance a ON a.shift_id=s.id AND a.staff_id=m.staff_id
        WHERE m.staff_id=$1 AND s.status<>'cancelled'
          AND s.business_date BETWEEN (now() AT TIME ZONE 'Asia/Kolkata')::date - 1 AND (now() AT TIME ZONE 'Asia/Kolkata')::date
        ORDER BY s.starts_at`, [a.id])).rows;
    const now = Date.now();
    const shifts = rows.map(r => {
      const start = new Date(r.starts_at).getTime(), end = new Date(r.ends_at).getTime(), deadline = new Date(r.close_deadline).getTime();
      let phase: string;
      if (r.checkout_at) phase = 'done';
      else if (r.auto_closed) phase = 'auto_closed';
      else if (r.checkin_at) phase = now < end ? 'on_duty' : now < deadline ? 'can_close' : 'auto_closed';
      else phase = now < start ? 'before' : now < end ? 'can_open' : 'missed';
      return {
        shiftId: r.id, locationId: r.location_id, locationName: r.location_name, businessDate: r.business_date,
        startsAt: r.starts_at, endsAt: r.ends_at, closeDeadline: r.close_deadline, shiftStatus: r.status, stallPinned: r.pinned,
        checkinAt: r.checkin_at, checkoutAt: r.checkout_at, phase,
        extension: r.extension, approvedMinutes: r.approved_minutes, extraMinutes: r.extra_minutes,
        lastToClose: r.others_on_duty === 0 && r.status === 'open',
      };
    }).filter(x => x.businessDate === new Date(now + 19800000).toISOString().slice(0, 10) || x.phase === 'can_close');
    return { serverTime: new Date(now).toISOString(), shifts };
  }

  /** Expected cash and UPI for the last person closing a stall shift. */
  @Get('attendance/expected/:shiftId')
  async expected(@Headers('authorization') h: string, @Param('shiftId') sid: string) {
    const a = await auth(h);
    const id = uuid(sid);
    if (!(await pool.query('SELECT 1 FROM shift_members WHERE shift_id=$1 AND staff_id=$2', [id, a.id])).rowCount && a.role !== 'super_admin') throw new ForbiddenException();
    const p = (await pool.query(SHIFT_MONEY_SQL, [id])).rows[0];
    // Part of the UPI that sellers confirmed by hand on the stall's own QR: check it in that QR's app.
    const o = (await pool.query('SELECT coalesce(sum(p.amount_paise),0) AS t FROM sale_payments p JOIN live_sales s ON s.id=p.sale_id WHERE s.shift_id=$1 AND p.qr_code_id IS NOT NULL', [id])).rows[0];
    return { shiftId: id, expectedCashPaise: num(p.cash), expectedUpiPaise: num(p.upi), expectedOfflinePaise: num(o.t) };
  }

  /** Open Shift: photo + GPS, between start and end of the shift. Opens the stall shift if it is the first. */
  @Post('attendance/checkin')
  async checkin(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const sid = uuid(b.shiftId);
    const fix = parseFix(b);
    const body = { ...b, photo: undefined, photoSha: String(b.photo ?? '').length }; // keep the idempotency hash small
    return operation(a, body, 'checkin', async (c, id) => {
      const s = (await c.query(`SELECT s.*, ${DAY_END_SQL} AS day_end FROM shifts s WHERE s.id=$1 FOR UPDATE`, [sid])).rows[0];
      if (!s) throw new NotFoundException('Unknown shift');
      if (!(await c.query('SELECT 1 FROM shift_members WHERE shift_id=$1 AND staff_id=$2', [sid, a.id])).rowCount) throw new ForbiddenException('You are not on this shift');
      if (s.status !== 'scheduled' && s.status !== 'open') throw new ConflictException('This shift is already closed');
      const now = Date.now();
      if (now < new Date(s.starts_at).getTime()) throw new ConflictException(`Open Shift unlocks at ${fmtTime(s.starts_at)}`);
      if (now >= new Date(s.ends_at).getTime()) throw new ConflictException('The time to open this shift has passed. You are marked absent for it.');
      if ((await c.query('SELECT 1 FROM shift_attendance WHERE shift_id=$1 AND staff_id=$2', [sid, a.id])).rowCount) throw new ConflictException('You have already opened this shift');
      const stall = (await c.query('SELECT name, latitude, longitude, geofence_m FROM locations WHERE id=$1', [s.location_id])).rows[0];
      const dist = checkFence(stall, fix);
      const photo = savePhoto(b.photo);
      await c.query(
        `INSERT INTO shift_attendance(shift_id,staff_id,checkin_photo,checkin_lat,checkin_lng,checkin_accuracy_m,checkin_distance_m,checkin_device_time)
         VALUES($1,$2,$3,$4,$5,$6,$7,$8)`, [sid, a.id, photo, fix.lat, fix.lng, fix.accuracy, dist, fix.deviceTime]);
      let shiftOpened = false, note: string | null = null;
      if (s.status === 'scheduled') {
        if ((await c.query("SELECT 1 FROM shifts WHERE location_id=$1 AND status='open'", [s.location_id])).rowCount) {
          note = 'The previous shift at this stall is still open. Selling starts for you when it is closed.';
        } else {
          await openShiftTx(c, s);
          await stallOpened(c, a.id, sid);
          shiftOpened = true;
        }
      }
      return { id, shiftId: sid, checkinAt: new Date().toISOString(), distanceM: dist, shiftOpened, note };
    });
  }

  /** Close Shift: photo + GPS, from shift end until 23:59 IST. The last one out counts cash and closes the stall. */
  @Post('attendance/checkout')
  async checkout(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const sid = uuid(b.shiftId);
    const fix = parseFix(b);
    const body = { ...b, photo: undefined, photoSha: String(b.photo ?? '').length };
    return operation(a, body, 'checkout', async (c, id) => {
      const s = (await c.query(`SELECT s.*, ${DAY_END_SQL} AS day_end FROM shifts s WHERE s.id=$1 FOR UPDATE`, [sid])).rows[0];
      if (!s) throw new NotFoundException('Unknown shift');
      const att = (await c.query('SELECT * FROM shift_attendance WHERE shift_id=$1 AND staff_id=$2 FOR UPDATE', [sid, a.id])).rows[0];
      if (!att) throw new ConflictException('You did not open this shift');
      if (att.checkout_at || att.auto_closed) throw new ConflictException('This shift is already closed for you');
      const now = Date.now();
      if (now < new Date(s.ends_at).getTime()) throw new ConflictException(`Close Shift unlocks at ${fmtTime(s.ends_at)}`);
      if (now >= new Date(s.day_end).getTime()) throw new ConflictException('Closing time (11:59 PM) has passed. This day is marked absent.');
      const stall = (await c.query('SELECT name, latitude, longitude, geofence_m FROM locations WHERE id=$1', [s.location_id])).rows[0];
      const others = (await c.query('SELECT 1 FROM shift_attendance WHERE shift_id=$1 AND staff_id<>$2 AND checkout_at IS NULL AND NOT auto_closed', [sid, a.id])).rowCount;
      const closesStall = s.status === 'open' && !others;
      let cash = 0, upi = 0;
      if (closesStall) {
        if (b.countedCashPaise === undefined || b.declaredUpiPaise === undefined) throw new ConflictException('You are the last one here: count the cash and UPI to close the stall');
        cash = money(b.countedCashPaise);
        upi = money(b.declaredUpiPaise);
      }
      const dist = checkFence(stall, fix);
      const photo = savePhoto(b.photo);
      await c.query(
        `UPDATE shift_attendance SET checkout_at=now(), checkout_photo=$3, checkout_lat=$4, checkout_lng=$5, checkout_accuracy_m=$6,
                checkout_distance_m=$7, checkout_device_time=$8, checkout_by=$2 WHERE shift_id=$1 AND staff_id=$2`,
        [sid, a.id, photo, fix.lat, fix.lng, fix.accuracy, dist, fix.deviceTime]);
      const closing = closesStall ? await closeShiftTx(c, s, a.id, cash, upi, b.notes ? str(b.notes, 2000) : null) : null;
      return { id, shiftId: sid, checkoutAt: new Date().toISOString(), distanceM: dist, stallClosed: closesStall, closing };
    });
  }

  /** Admin / auditor / stall manager: attendance for one day with photo ids, distances and status. */
  @Get('attendance')
  async list(@Headers('authorization') h: string, @Query() q: any) {
    const a = await auth(h);
    if (!['super_admin', 'auditor', 'stall_manager'].includes(a.role)) throw new ForbiddenException();
    const d = typeof q.date === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(q.date) ? q.date : new Date(Date.now() + 19800000).toISOString().slice(0, 10);
    const rows = (await pool.query(
      `SELECT s.id AS shift_id, s.location_id, l.name AS location_name, s.starts_at, s.ends_at, s.status AS shift_status,
              w.id AS staff_id, COALESCE(p.full_name, w.display_name, w.username) AS staff_name, w.employee_code,
              a.checkin_at, a.checkin_photo, a.checkin_distance_m, a.checkin_accuracy_m, a.checkin_device_time,
              a.checkout_at, a.checkout_photo, a.checkout_distance_m, a.checkout_accuracy_m, a.checkout_device_time,
              a.checkout_by, a.auto_closed, ${approvedMinutes('m.staff_id')} AS approved_minutes, ${extraMinutes('m.staff_id')} AS extra_minutes, (l.latitude IS NOT NULL) AS pinned, now() >= ${DAY_END_SQL} AS day_over
         FROM shifts s JOIN locations l ON l.id=s.location_id
         JOIN shift_members m ON m.shift_id=s.id JOIN staff w ON w.id=m.staff_id
         LEFT JOIN staff_profiles p ON p.staff_id=w.id
         LEFT JOIN shift_attendance a ON a.shift_id=s.id AND a.staff_id=w.id
        WHERE s.business_date=$1 AND s.status<>'cancelled'
          AND ($3 IN ('super_admin','auditor') OR EXISTS(SELECT 1 FROM staff_locations x WHERE x.staff_id=$2 AND x.location_id=s.location_id))
        ORDER BY l.name, s.starts_at, staff_name`, [d, a.id, a.role])).rows;
    const now = Date.now();
    return {
      date: d,
      rows: rows.map(r => {
        const late = r.checkin_at ? Math.max(0, Math.round((new Date(r.checkin_at).getTime() - new Date(r.starts_at).getTime()) / 60000)) : null;
        let status: string;
        if (r.checkout_at) status = 'present';
        else if (r.auto_closed || (r.checkin_at && r.day_over)) status = 'absent_not_closed';
        else if (r.checkin_at) status = 'on_duty';
        else status = now >= new Date(r.ends_at).getTime() ? 'absent' : 'not_yet';
        return {
          shiftId: r.shift_id, locationId: r.location_id, locationName: r.location_name, startsAt: r.starts_at, endsAt: r.ends_at, shiftStatus: r.shift_status,
          staffId: r.staff_id, staffName: r.staff_name, employeeCode: r.employee_code, stallPinned: r.pinned, status, lateMinutes: late,
          workedMinutes: r.checkin_at && r.checkout_at ? Math.round((new Date(r.checkout_at).getTime() - new Date(r.checkin_at).getTime()) / 60000) : null,
          approvedMinutes: r.approved_minutes, extraMinutes: r.extra_minutes,
          checkin: r.checkin_at ? { at: r.checkin_at, photoId: r.checkin_photo, distanceM: r.checkin_distance_m, accuracyM: r.checkin_accuracy_m, deviceTime: r.checkin_device_time } : null,
          checkout: r.checkout_at ? { at: r.checkout_at, photoId: r.checkout_photo, distanceM: r.checkout_distance_m, accuracyM: r.checkout_accuracy_m, deviceTime: r.checkout_device_time, byOther: r.checkout_by && r.checkout_by !== r.staff_id } : null,
        };
      }),
    };
  }

  /** The JPEG for one check-in / check-out (admin, auditor, stall manager of that stall, or the worker). */
  @Get('attendance/photo/:id')
  async photo(@Headers('authorization') h: string, @Param('id') pid: string, @Res() res: any) {
    const a = await auth(h);
    const id = uuid(pid);
    const r = (await pool.query(
      `SELECT a.staff_id, s.location_id FROM shift_attendance a JOIN shifts s ON s.id=a.shift_id WHERE a.checkin_photo=$1 OR a.checkout_photo=$1`, [id])).rows[0];
    if (!r) throw new NotFoundException();
    const ok = ['super_admin', 'auditor'].includes(a.role) || r.staff_id === a.id ||
      (a.role === 'stall_manager' && (await pool.query('SELECT 1 FROM staff_locations WHERE staff_id=$1 AND location_id=$2', [a.id, r.location_id])).rowCount);
    if (!ok) throw new ForbiddenException();
    const file = join(PHOTO_DIR, id + '.jpg');
    if (!existsSync(file)) throw new NotFoundException('Photo file missing');
    res.setHeader('Content-Type', 'image/jpeg');
    res.setHeader('Cache-Control', 'private, max-age=86400');
    res.end(readFileSync(file));
  }

  /** Admin: pin a stall to the current GPS point (stand at the stall), with a radius in metres. */
  @Post('locations/pin')
  async pin(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    admin(a);
    const l = uuid(b.locationId);
    const fix = parseFix(b);
    const radius = b.radiusM === undefined ? 150 : Number(b.radiusM);
    if (!Number.isInteger(radius) || radius < 20 || radius > 5000) throw new BadRequestException('Radius must be 20 to 5000 m');
    const r = await pool.query("UPDATE locations SET latitude=$2, longitude=$3, geofence_m=$4 WHERE id=$1 AND kind='stall' RETURNING id, name, latitude, longitude, geofence_m", [l, fix.lat, fix.lng, radius]);
    if (!r.rowCount) throw new BadRequestException('Invalid stall');
    return r.rows[0];
  }

  /** Admin: run the 23:59 sweep now (it also runs every minute on the server). */
  @Post('attendance/sweep')
  async sweep(@Headers('authorization') h: string) {
    admin(await auth(h));
    return sweepAttendance();
  }
}
