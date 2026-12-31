// More time on a shift: the worker asks, the super admin approves or declines. The extra time that counts is what was
// really worked after the shift end, never more than what was approved.
import { BadRequestException, Body, ConflictException, Controller, ForbiddenException, Get, Headers, NotFoundException, Post, Query } from '@nestjs/common';
import { admin, auth, operation, pool, str, uuid } from './core';
import { extensionAsked, extensionDecided } from './notifications';

const DAY_END = "((s.business_date + time '23:59') AT TIME ZONE 'Asia/Kolkata')";
const NAME = 'coalesce(p.full_name, w.display_name, w.username)';

/** Approved minutes of a member on a shift. Needs aliases s = shifts and a = shift_attendance; [who] = the staff id column. */
export const approvedMinutes = (who = 'a.staff_id') =>
  `coalesce((SELECT sum(e.minutes) FROM shift_extensions e WHERE e.shift_id=s.id AND e.staff_id=${who} AND e.status='approved'),0)::int`;
/** Extra minutes that count: worked after the end of the shift, at most what was approved. */
export const extraMinutes = (who = 'a.staff_id') =>
  `greatest(0, least(${approvedMinutes(who)}, coalesce(floor(extract(epoch FROM a.checkout_at - s.ends_at)/60),0)::int))`;

const LIST = `SELECT e.id, e.shift_id AS "shiftId", e.staff_id AS "staffId", ${NAME} AS "staffName", l.name AS "locationName", s.business_date::text AS "businessDate",
    s.starts_at AS "startsAt", s.ends_at AS "endsAt", e.minutes, e.reason, e.status, e.requested_at AS "requestedAt", e.decided_at AS "decidedAt", e.note,
    coalesce(dp.full_name, d.display_name, d.username) AS "decidedBy", ${extraMinutes('e.staff_id')} AS "workedMinutes"
  FROM shift_extensions e JOIN shifts s ON s.id=e.shift_id JOIN locations l ON l.id=s.location_id JOIN staff w ON w.id=e.staff_id
  LEFT JOIN staff_profiles p ON p.staff_id=w.id LEFT JOIN staff d ON d.id=e.decided_by LEFT JOIN staff_profiles dp ON dp.staff_id=d.id
  LEFT JOIN shift_attendance a ON a.shift_id=e.shift_id AND a.staff_id=e.staff_id`;

@Controller()
export class ExtensionsApi {
  /** {shiftId, minutes, reason?} for the worker's own shift, until the day ends. */
  @Post('me/extensions')
  async ask(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const shiftId = uuid(b.shiftId), minutes = b.minutes, reason = b.reason ? str(b.reason, 300) : null;
    if (!Number.isInteger(minutes) || minutes < 5 || minutes > 720) throw new BadRequestException('Choose how much more time you need');
    return operation(a, b, 'extensionAsk', async (c, id) => {
      const s = (await c.query(`SELECT s.status, now()>=${DAY_END} AS over, s.ends_at + make_interval(mins => $3) > ${DAY_END} AS late,
          a.checkout_at IS NOT NULL OR coalesce(a.auto_closed,false) AS done
        FROM shifts s JOIN shift_members m ON m.shift_id=s.id AND m.staff_id=$2 LEFT JOIN shift_attendance a ON a.shift_id=s.id AND a.staff_id=$2 WHERE s.id=$1`, [shiftId, a.id, minutes])).rows[0];
      if (!s) throw new ForbiddenException('You are not on this shift');
      if (s.over || s.done || !['scheduled', 'open'].includes(s.status)) throw new ConflictException('This shift is already over');
      if (s.late) throw new BadRequestException('The shift must end before 11:59 PM. Ask for less time');
      if ((await c.query("SELECT 1 FROM shift_extensions WHERE shift_id=$1 AND staff_id=$2 AND status='pending'", [shiftId, a.id])).rowCount) throw new ConflictException('Your request is already waiting for an answer');
      await c.query('INSERT INTO shift_extensions(id,shift_id,staff_id,minutes,reason) VALUES($1,$2,$3,$4,$5)', [id, shiftId, a.id, minutes, reason]);
      await extensionAsked(c, a.id, id);
      return { id, status: 'pending' };
    });
  }

  @Get('me/extensions')
  async mine(@Headers('authorization') h: string) {
    const a = await auth(h);
    return (await pool.query(`${LIST} WHERE e.staff_id=$1 ORDER BY e.requested_at DESC LIMIT 30`, [a.id])).rows;
  }

  /** ?status=pending for the waiting ones only. */
  @Get('extensions')
  async list(@Headers('authorization') h: string, @Query('status') status?: string) {
    const a = await auth(h);
    if (!['super_admin', 'auditor'].includes(a.role)) throw new ForbiddenException();
    return (await pool.query(`${LIST} WHERE $1::text IS NULL OR e.status=$1 ORDER BY (e.status='pending') DESC, e.requested_at DESC LIMIT 200`, [status || null])).rows;
  }

  /** {extensionId, approve, minutes?, note?}: the admin may approve less or more than was asked. */
  @Post('extensions/decide')
  async decide(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    admin(a);
    const ext = uuid(b.extensionId), note = b.note ? str(b.note, 300) : null;
    if (typeof b.approve !== 'boolean') throw new BadRequestException('approve required');
    if (b.minutes !== undefined && (!Number.isInteger(b.minutes) || b.minutes < 5 || b.minutes > 720)) throw new BadRequestException('Invalid minutes');
    return operation(a, b, 'extensionDecide', async (c, id) => {
      const e = (await c.query('SELECT status FROM shift_extensions WHERE id=$1 FOR UPDATE', [ext])).rows[0];
      if (!e) throw new NotFoundException('Unknown request');
      if (e.status !== 'pending') throw new ConflictException(`This request is already ${e.status}`);
      await c.query('UPDATE shift_extensions SET status=$2, minutes=coalesce($3,minutes), decided_by=$4, decided_at=now(), note=$5 WHERE id=$1',
        [ext, b.approve ? 'approved' : 'declined', b.approve ? b.minutes ?? null : null, a.id, note]);
      await extensionDecided(c, a.id, ext);
      return { id, status: b.approve ? 'approved' : 'declined' };
    });
  }
}
