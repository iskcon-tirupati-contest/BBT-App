// Log in with a mobile number and a 6-digit code sent by WhatsApp (besides username + password).
//
// Sent through Exotel, from the server's settings file. The app hides this login while any of them is missing:
//   EXOTEL_ACCOUNT_SID, EXOTEL_API_KEY, EXOTEL_API_TOKEN, EXOTEL_WA_FROM (+91...),
//   EXOTEL_OTP_TEMPLATE (an approved AUTHENTICATION template, language en), EXOTEL_API_BASE_URL (default https://api.exotel.com)
import { BadRequestException, Body, Controller, Get, HttpException, Post, ServiceUnavailableException } from '@nestjs/common';
import { randomBytes, randomInt, timingSafeEqual } from 'node:crypto';
import { hash, pool, str, tx } from './core';

const EXPIRY_MIN = 5, RESEND_S = 30, MAX_PER_HOUR = 5, MAX_TRIES = 5;

/** Indian mobile as 10 digits, or null. Accepts +91, 0 and spaces in front. */
export function mobile10(v: any): string | null {
  const d = String(v ?? '').replace(/\D/g, '').replace(/^(0091|91|0)(?=\d{10}$)/, '');
  return /^[6-9]\d{9}$/.test(d) ? d : null;
}
/** SQL for the last 10 digits of a stored mobile (stored as typed: spaces, +91 ...). */
export const MOBILE_SQL = `right(regexp_replace(coalesce(p.mobile,''),'\\D','','g'),10)`;

export function otpEnabled(): boolean {
  const e = process.env;
  return !!(e.EXOTEL_ACCOUNT_SID && e.EXOTEL_API_KEY && e.EXOTEL_API_TOKEN && e.EXOTEL_WA_FROM && e.EXOTEL_OTP_TEMPLATE);
}

/** Creates the 12-hour session and the reply both kinds of login return. */
export async function startSession(r: any) {
  const token = randomBytes(32).toString('hex');
  await pool.query('DELETE FROM sessions WHERE expires_at<now()');
  await pool.query("INSERT INTO sessions(token_hash,staff_id,expires_at) VALUES($1,$2,now()+interval '12 hours')", [hash(token), r.id]);
  return { token, id: r.id, role: r.role, username: r.username, displayName: r.display_name || r.username, employeeCode: r.employee_code || null };
}

async function sendWhatsApp(mobile: string, otp: string) {
  const e = process.env, parameters = [{ type: 'text', text: otp }];
  const res = await fetch(`${e.EXOTEL_API_BASE_URL || 'https://api.exotel.com'}/v2/accounts/${e.EXOTEL_ACCOUNT_SID}/messages`, {
    method: 'POST', signal: AbortSignal.timeout(10000),
    headers: { 'content-type': 'application/json', authorization: 'Basic ' + Buffer.from(`${e.EXOTEL_API_KEY}:${e.EXOTEL_API_TOKEN}`).toString('base64') },
    body: JSON.stringify({ whatsapp: { messages: [{ from: e.EXOTEL_WA_FROM, to: '+91' + mobile, content: { recipient_type: 'individual', type: 'template',
      // WhatsApp wants the code twice: in the text and in the button.
      template: { name: e.EXOTEL_OTP_TEMPLATE, language: { code: 'en', policy: 'deterministic' }, components: [
        { type: 'body', parameters }, { type: 'button', sub_type: 'url', index: '0', parameters }] } } }] } }),
  });
  const m = await res.json().then((j: any) => j?.response?.whatsapp?.messages?.[0], () => null);
  // Exotel can answer 2xx and still refuse the message inside.
  if (!res.ok || m?.status !== 'success') throw new Error(`Exotel replied ${res.status} ${m?.error_data?.code ?? ''} ${m?.error_data?.message ?? ''}`.trim());
}

@Controller()
export class LoginOtpApi {
  /** What the login screen may offer. Public. */
  @Get('auth/options')
  options() { return { password: true, otp: otpEnabled(), otpBy: 'whatsapp' }; }

  @Post('auth/otp/send')
  async send(@Body() b: any) {
    if (!otpEnabled()) throw new ServiceUnavailableException('Login by mobile number is not switched on. Use your username and password');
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
      try { await sendWhatsApp(mobile, code); } catch (e: any) {
        console.error('[otp] code not sent:', e?.message);
        await pool.query('DELETE FROM login_codes WHERE id=$1', [row.id]);
        throw new ServiceUnavailableException('The WhatsApp message could not be sent. Use your username and password');
      }
    }
    // Same answer for unknown numbers, so nobody can find out which numbers belong to staff.
    return { ok: true, resendAfterS: RESEND_S, expiresInMin: EXPIRY_MIN, message: 'If this number is registered, the code is on its way by WhatsApp. No message? Ask the admin to check your mobile number' };
  }

  @Post('auth/otp/verify')
  async verifyCode(@Body() b: any) {
    const mobile = mobile10(b?.mobile), code = str(b?.code, 10);
    if (!mobile || !/^\d{6}$/.test(code)) throw new BadRequestException('Enter the 6-digit code from WhatsApp');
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
