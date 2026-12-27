// Log in with a mobile number and a 6-digit SMS code (besides username + password).
//
// Off until an SMS provider is set in the server .env; the app hides the option while it is off.
//   OTP_SMS_URL      the provider's "send" address with {mobile} (10 digits) and {otp} in it
//   OTP_SMS_METHOD   GET or POST (default POST)
//   OTP_SMS_HEADERS  JSON object with the provider's key, e.g. {"authkey":"..."}
//   OTP_SMS_BODY     optional JSON body, also with {mobile} and {otp}
import { BadRequestException, Body, Controller, Get, HttpException, Post, ServiceUnavailableException } from '@nestjs/common';
import { randomBytes, randomInt, timingSafeEqual } from 'node:crypto';
import { hash, pool, str, tx } from './core';

const EXPIRY_MIN = 10, RESEND_S = 30, MAX_PER_HOUR = 5, MAX_TRIES = 5;

/** Indian mobile as 10 digits, or null. Accepts +91, 0 and spaces in front. */
export function mobile10(v: any): string | null {
  const d = String(v ?? '').replace(/\D/g, '').replace(/^(0091|91|0)(?=\d{10}$)/, '');
  return /^[6-9]\d{9}$/.test(d) ? d : null;
}
/** SQL for the last 10 digits of a stored mobile (stored as typed: spaces, +91 ...). */
export const MOBILE_SQL = `right(regexp_replace(coalesce(p.mobile,''),'\\D','','g'),10)`;

export function otpEnabled(): boolean {
  const u = process.env.OTP_SMS_URL || '';
  return u.includes('{otp}') || (process.env.OTP_SMS_BODY || '').includes('{otp}');
}

/** Creates the 12-hour session and the reply both kinds of login return. */
export async function startSession(r: any) {
  const token = randomBytes(32).toString('hex');
  await pool.query('DELETE FROM sessions WHERE expires_at<now()');
  await pool.query("INSERT INTO sessions(token_hash,staff_id,expires_at) VALUES($1,$2,now()+interval '12 hours')", [hash(token), r.id]);
  return { token, id: r.id, role: r.role, username: r.username, displayName: r.display_name || r.username, employeeCode: r.employee_code || null };
}

async function sendSms(mobile: string, otp: string) {
  const fill = (s: string) => s.replace(/\{mobile\}/g, mobile).replace(/\{otp\}/g, otp);
  const method = (process.env.OTP_SMS_METHOD || 'POST').toUpperCase();
  const body = process.env.OTP_SMS_BODY && method !== 'GET' ? fill(process.env.OTP_SMS_BODY) : undefined;
  const headers = { ...(body ? { 'content-type': 'application/json' } : {}), ...JSON.parse(process.env.OTP_SMS_HEADERS || '{}') };
  const res = await fetch(fill(process.env.OTP_SMS_URL as string), { method, headers, body, signal: AbortSignal.timeout(10000) });
  const text = await res.text();
  // Some providers answer 200 with an error inside.
  let refused = !res.ok;
  try {
    const j = JSON.parse(text);
    if (j && (String(j.type ?? j.status ?? j.Status ?? '').toLowerCase() === 'error' || j.return === false)) refused = true;
  } catch { /* plain-text reply */ }
  if (refused) throw new Error(`provider replied ${res.status}`);
}

@Controller()
export class LoginOtpApi {
  /** What the login screen may offer. Public. */
  @Get('auth/options')
  options() { return { password: true, otp: otpEnabled() }; }

  @Post('auth/otp/send')
  async send(@Body() b: any) {
    if (!otpEnabled()) throw new ServiceUnavailableException('SMS login is not switched on. Use your username and password');
    const mobile = mobile10(b?.mobile);
    if (!mobile) throw new BadRequestException('Enter a 10-digit mobile number');
    const code = String(randomInt(0, 1_000_000)).padStart(6, '0');
    const row = await tx(async c => {
      await c.query('SELECT pg_advisory_xact_lock(hashtextextended($1,0))', ['otp:' + mobile]);
      await c.query("DELETE FROM login_codes WHERE created_at < now() - interval '1 day'");
      const recent = (await c.query(`SELECT count(*)::int AS n, coalesce(extract(epoch FROM now()-max(created_at)), 1e9)::float AS ago
        FROM login_codes WHERE mobile=$1 AND created_at > now() - interval '1 hour'`, [mobile])).rows[0];
      if (recent.ago < RESEND_S) throw new BadRequestException(`Please wait ${Math.ceil(RESEND_S - recent.ago)} seconds, then ask for a new code`);
      if (recent.n >= MAX_PER_HOUR) throw new BadRequestException('Too many codes asked for this number. Try after one hour, or use your password');
      const people = (await c.query(`SELECT s.id FROM staff s JOIN staff_profiles p ON p.staff_id=s.id WHERE s.active AND ${MOBILE_SQL}=$1`, [mobile])).rows;
      // Two people on one number: we could not tell who is logging in, so nobody gets a code.
      const staffId = people.length === 1 ? people[0].id : null;
      return (await c.query(`INSERT INTO login_codes(mobile, staff_id, code_hash, expires_at) VALUES($1,$2,$3,now()+make_interval(mins=>$4)) RETURNING id, staff_id`,
        [mobile, staffId, hash(`${mobile}:${code}`), EXPIRY_MIN])).rows[0];
    });
    if (row.staff_id) {
      try { await sendSms(mobile, code); } catch (e: any) {
        console.error('[otp] SMS not sent:', e?.message);
        await pool.query('DELETE FROM login_codes WHERE id=$1', [row.id]);
        throw new ServiceUnavailableException('The SMS could not be sent. Use your username and password');
      }
    }
    // Same answer for unknown numbers, so nobody can find out which numbers belong to staff.
    return { ok: true, resendAfterS: RESEND_S, expiresInMin: EXPIRY_MIN, message: 'If this number is registered, the code is on its way. No SMS? Ask the admin to check your mobile number' };
  }

  @Post('auth/otp/verify')
  async verifyCode(@Body() b: any) {
    const mobile = mobile10(b?.mobile), code = str(b?.code, 10);
    if (!mobile || !/^\d{6}$/.test(code)) throw new BadRequestException('Enter the 6-digit code from the SMS');
    // Count the try first, in one statement, so parallel guesses cannot slip past the limit. Only the newest code works.
    const row = (await pool.query(`UPDATE login_codes SET attempts=attempts+1
      WHERE id=(SELECT id FROM login_codes WHERE mobile=$1 ORDER BY created_at DESC LIMIT 1)
        AND used_at IS NULL AND expires_at>now() AND attempts<$2 RETURNING *`, [mobile, MAX_TRIES])).rows[0];
    if (!row) throw new BadRequestException('This code is no longer valid. Ask for a new one');
    const right = timingSafeEqual(Buffer.from(row.code_hash), Buffer.from(hash(`${mobile}:${code}`)));
    if (!right || !row.staff_id) {
      const left = MAX_TRIES - row.attempts;
      throw new BadRequestException(left > 0 ? `Wrong code. ${left} ${left === 1 ? 'try' : 'tries'} left` : 'Wrong code. Ask for a new one');
    }
    const used = await pool.query('UPDATE login_codes SET used_at=now() WHERE id=$1 AND used_at IS NULL', [row.id]);
    if (!used.rowCount) throw new BadRequestException('This code was already used. Ask for a new one');
    const s = (await pool.query('SELECT * FROM staff WHERE id=$1 AND active', [row.staff_id])).rows[0];
    if (!s) throw new HttpException('This account is switched off', 403);
    return startSession(s);
  }
}
