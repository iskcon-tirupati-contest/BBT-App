// People register themselves on brihatmridangavidyalaya.com/staff_registration. The number is confirmed with a WhatsApp code first,
// because it later works as a login. The admin checks the details and papers under Staff > Approvals: approving makes the
// account (verified and locked) and tells the person by WhatsApp; declining deletes their details and papers.
//
// Optional settings: EXOTEL_STAFF_NEW_TEMPLATE (to the admin: name, mobile), EXOTEL_STAFF_OK_TEMPLATE (to the person: name, username;
// with EXOTEL_STAFF_OK_PARAMS=name only the name).
// Without them everything works except that message.
import { BadRequestException, Body, ConflictException, Controller, Get, Headers, NotFoundException, Param, Post, Res, ServiceUnavailableException, UnauthorizedException } from '@nestjs/common';
import { randomBytes, randomUUID } from 'node:crypto';
import type { PoolClient } from 'pg';
import { admin, auth, hash, operation, password, pool, str, tx, uuid } from './core';
import { registrationSent } from './notifications';
import { MOBILE_SQL, freeMobile, mobile10, otpEnabled, sendCode, sendTemplate, useCode } from './login-otp';
import { StaffProfile, parseStaffProfile, profileRow, upsertStaffProfile } from './staff-hr';
import { MANY, MAX_MANY, TICK, readUpload, removeDocFile, saveDocFile, sendDocFile } from './staff-self';

const NEEDED: [string, string][] = [['photo', 'your photo'], ['aadhaar', 'your Aadhaar'], ['bank_passbook', 'your bank passbook']];
const ROLES = ['seller', 'stall_manager', 'godown_manager', 'allocation_manager', 'auditor', 'bbt_admin'];
const MAX_FILES = 15;
const LIST_DOCS = 'SELECT id, kind, mime, size_bytes, file_name, uploaded_at FROM staff_registration_documents WHERE registration_id=$1 ORDER BY kind, uploaded_at';

/** Unfinished forms go after 2 days, declined ones after 90, with their files. */
async function purge() {
  const files = await tx(async c => {
    const old = (await c.query(`SELECT id FROM staff_registrations WHERE (status='draft' AND updated_at < now() - interval '2 days')
      OR (status='declined' AND updated_at < now() - interval '90 days') FOR UPDATE SKIP LOCKED`)).rows.map(r => r.id);
    const ids = (await c.query('SELECT id FROM staff_registration_documents WHERE registration_id = ANY($1)', [old])).rows.map(r => r.id);
    await c.query('DELETE FROM staff_registrations WHERE id = ANY($1)', [old]);
    return ids as string[];
  });
  files.forEach(f => removeDocFile(f));
}

/** The person's own form, by the secret their browser got after the code. Locked until the transaction ends. */
async function mine(c: PoolClient, token: any) {
  if (typeof token !== 'string' || !/^[0-9a-f]{64}$/.test(token)) throw new UnauthorizedException('Please confirm your number again');
  const r = (await c.query('SELECT * FROM staff_registrations WHERE token_hash=$1 AND token_expires_at>now() FOR UPDATE', [hash(token)])).rows[0];
  if (!r) throw new UnauthorizedException('Please confirm your number again');
  return r;
}
function mustBeOpen(r: any) {
  if (r.status === 'pending') throw new ConflictException('Your form is already sent. The admin is checking it');
}

/** ravi, ravi2, ravi3 ... from the first name. */
async function suggestUsername(name: string): Promise<string> {
  let base = name.normalize('NFKD').toLowerCase().split(/\s+/).map(w => w.replace(/[^a-z0-9]/g, '')).find(w => w.length >= 3) ?? 'staff';
  base = base.slice(0, 30);
  const taken = new Set((await pool.query('SELECT lower(username) AS u FROM staff WHERE lower(username) LIKE $1', [base + '%'])).rows.map(r => r.u));
  for (let i = 1; ; i++) { const u = i === 1 ? base : base + i; if (!taken.has(u)) return u; }
}

@Controller()
export class StaffRegistrationApi {
  // ---------- public page ----------
  @Post('registration/code')
  async code(@Body() b: any) {
    if (!otpEnabled()) throw new ServiceUnavailableException('Registration is not open right now');
    const mobile = mobile10(b?.mobile);
    if (!mobile) throw new BadRequestException('Enter a 10-digit mobile number');
    await purge();
    await sendCode('register', mobile);
    return { ok: true };
  }

  /** Only the owner of the number learns whether it already has an account or a form. */
  @Post('registration/verify')
  async verifyCode(@Body() b: any) {
    const mobile = mobile10(b?.mobile), code = str(b?.code, 10);
    if (!mobile || !/^\d{6}$/.test(code)) throw new BadRequestException('Enter the 6-digit code from WhatsApp');
    await useCode('register', mobile, code);
    return tx(async c => {
      await c.query('SELECT pg_advisory_xact_lock(hashtextextended($1,0))', ['mobile:' + mobile]);
      if ((await c.query(`SELECT 1 FROM staff_profiles p WHERE ${MOBILE_SQL}=$1`, [mobile])).rowCount) return { status: 'account' };
      const token = randomBytes(32).toString('hex');
      const r = (await c.query(`INSERT INTO staff_registrations(mobile, token_hash, token_expires_at) VALUES($1,$2,now()+interval '1 day')
        ON CONFLICT (mobile) DO UPDATE SET token_hash=EXCLUDED.token_hash, token_expires_at=EXCLUDED.token_expires_at, updated_at=now() RETURNING id, status, reason`, [mobile, hash(token)])).rows[0];
      return { status: r.status, reason: r.reason, token, documents: (await c.query(LIST_DOCS, [r.id])).rows };
    });
  }

  /** Used when the page is opened again. */
  @Post('registration/state')
  async state(@Body() b: any) {
    return tx(async c => { const r = await mine(c, b?.token); return { status: r.status, reason: r.reason, mobile: r.mobile, documents: (await c.query(LIST_DOCS, [r.id])).rows }; });
  }

  @Post('registration/document')
  async upload(@Body() b: any) {
    const { buf, mime, name } = readUpload(b), docId = randomUUID();
    let replaced: string[] = [], wrote = false;
    try {
      await tx(async c => {
        const r = await mine(c, b.token);
        mustBeOpen(r);
        if (!MANY.has(b.kind)) replaced = (await c.query('DELETE FROM staff_registration_documents WHERE registration_id=$1 AND kind=$2 RETURNING id', [r.id, b.kind])).rows.map(x => x.id);
        const n = (await c.query('SELECT count(*)::int AS n, count(*) FILTER (WHERE kind=$2)::int AS same FROM staff_registration_documents WHERE registration_id=$1', [r.id, b.kind])).rows[0];
        if (n.n >= MAX_FILES || n.same >= MAX_MANY) throw new BadRequestException('Too many files. Remove one first');
        await c.query('INSERT INTO staff_registration_documents(id,registration_id,kind,mime,size_bytes,file_name) VALUES($1,$2,$3,$4,$5,$6)', [docId, r.id, b.kind, mime, buf.length, name]);
        await c.query('UPDATE staff_registrations SET updated_at=now() WHERE id=$1', [r.id]);
        wrote = true;
        saveDocFile(docId, buf);
      });
    } catch (e) {
      if (wrote) removeDocFile(docId);
      throw e;
    }
    replaced.forEach(f => removeDocFile(f));
    return { id: docId, kind: b.kind, file_name: name };
  }

  @Post('registration/document/remove')
  async removeDocument(@Body() b: any) {
    const docId = uuid(b?.documentId);
    await tx(async c => {
      const r = await mine(c, b.token);
      mustBeOpen(r);
      if (!(await c.query('DELETE FROM staff_registration_documents WHERE id=$1 AND registration_id=$2', [docId, r.id])).rowCount) throw new NotFoundException('Unknown document');
    });
    removeDocFile(docId);
    return { ok: true };
  }

  @Post('registration/submit')
  async submit(@Body() b: any) {
    const p = parseStaffProfile({ ...b, displayName: undefined, dateOfJoining: undefined, hasPassportPhoto: undefined, docResume: undefined, docBankPassbook: undefined, docAadhar: undefined, docReferenceAadhar: undefined });
    if (!p.fullName) throw new BadRequestException('Full name is required');
    if (!p.dateOfBirth) throw new BadRequestException('Date of birth is required');
    if (!p.presentAddress) throw new BadRequestException('Address is required');
    if (typeof b.password !== 'string' || b.password.trim() !== b.password || b.password.length < 8 || b.password.length > 256) throw new BadRequestException('Password needs at least 8 characters, without a space at the start or end');
    if (b.consent !== true) throw new BadRequestException('Please agree to the use of your details');
    const mobile = await tx(async c => {
      const r = await mine(c, b.token);
      mustBeOpen(r);
      const have = new Set((await c.query('SELECT kind FROM staff_registration_documents WHERE registration_id=$1', [r.id])).rows.map(x => x.kind));
      const missing = NEEDED.filter(([k]) => !have.has(k)).map(([, l]) => l);
      if (missing.length) throw new BadRequestException('Please add ' + missing.join(', '));
      p.mobile = await freeMobile(c, r.mobile, null, false);
      await c.query(`UPDATE staff_registrations SET status='pending', full_name=$2, details=$3, password_hash=$4, reason=NULL, submitted_at=now(), decided_at=NULL, decided_by=NULL, updated_at=now() WHERE id=$1`,
        [r.id, p.fullName, JSON.stringify(p), password(b.password)]);
      await registrationSent(c, p.fullName!);
      return r.mobile as string;
    });
    void this.tellAdmins(p.fullName, mobile);
    return { status: 'pending' };
  }

  private async tellAdmins(name: string, mobile: string) {
    const template = process.env.EXOTEL_STAFF_NEW_TEMPLATE;
    if (!template || !otpEnabled()) return;
    try {
      const admins = (await pool.query(`SELECT DISTINCT ${MOBILE_SQL} AS m FROM staff s JOIN staff_profiles p ON p.staff_id=s.id WHERE s.active AND s.role='super_admin'`)).rows;
      for (const { m } of admins) if (mobile10(m)) await sendTemplate(m, template, [name.replace(/\s+/g, ' '), mobile]);
    } catch (e: any) { console.error('[registration] admin not told:', e?.message); }
  }

  // ---------- admin ----------
  @Get('registrations')
  async list(@Headers('authorization') h: string) {
    admin(await auth(h));
    return (await pool.query(`SELECT r.id, r.full_name, r.mobile, r.submitted_at,
      (SELECT d.id FROM staff_registration_documents d WHERE d.registration_id=r.id AND d.kind='photo') AS photo_id
      FROM staff_registrations r WHERE r.status='pending' ORDER BY r.submitted_at`)).rows;
  }

  @Get('registrations/documents/:id')
  async file(@Headers('authorization') h: string, @Param('id') raw: string, @Res() res: any) {
    admin(await auth(h));
    const id = uuid(raw);
    const d = (await pool.query('SELECT mime FROM staff_registration_documents WHERE id=$1', [id])).rows[0];
    if (!d) throw new NotFoundException('Unknown document');
    sendDocFile(res, id, d.mime);
  }

  @Get('registrations/:id')
  async one(@Headers('authorization') h: string, @Param('id') raw: string) {
    admin(await auth(h));
    const r = (await pool.query("SELECT * FROM staff_registrations WHERE id=$1 AND status='pending'", [uuid(raw)])).rows[0];
    if (!r) throw new NotFoundException('This registration is no longer waiting');
    // Someone who already works here may register again by mistake: show accounts with the same name.
    const sameName = (await pool.query(`SELECT s.username, s.active FROM staff s LEFT JOIN staff_profiles p ON p.staff_id=s.id
      WHERE s.role<>'super_admin' AND lower(coalesce(p.full_name, s.display_name, ''))=lower($1) ORDER BY 1 LIMIT 5`, [r.full_name])).rows;
    return { id: r.id, submittedAt: r.submitted_at, profile: profileRow(r.details as StaffProfile), documents: (await pool.query(LIST_DOCS, [r.id])).rows, suggestedUsername: await suggestUsername(r.full_name), sameName };
  }

  /** {registrationId, username, role, locationIds?} makes the account, verified and locked. */
  @Post('registrations/approve')
  async approve(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    admin(a);
    const regId = uuid(b.registrationId), username = str(b.username, 100);
    if (!/^[A-Za-z0-9_.-]{3,100}$/.test(username)) throw new BadRequestException('Username: at least 3 letters or digits, no spaces');
    if (!ROLES.includes(b.role)) throw new BadRequestException('Choose a role');
    const places = b.locationIds === undefined ? [] : b.locationIds;
    if (!Array.isArray(places) || places.length > 100) throw new BadRequestException('Invalid location');
    let fresh = false;
    const r = await operation(a, b, 'registrationApprove', async (c, id) => {
      const g = (await c.query("SELECT * FROM staff_registrations WHERE id=$1 AND status='pending' FOR UPDATE", [regId])).rows[0];
      if (!g) throw new ConflictException('This registration is no longer waiting');
      if ((await c.query('SELECT 1 FROM staff WHERE lower(username)=lower($1)', [username])).rowCount) throw new ConflictException(`Username ${username} is already taken`);
      const p = g.details as StaffProfile;
      p.mobile = await freeMobile(c, g.mobile, null, true);
      const staffId = (await c.query('INSERT INTO staff(username,password_hash,role,display_name) VALUES($1,$2,$3,$4) RETURNING id', [username, g.password_hash, b.role, p.fullName])).rows[0].id;
      for (const l of new Set<string>(places.map(uuid))) {
        if (!(await c.query('SELECT 1 FROM locations WHERE id=$1 AND active', [l])).rowCount) throw new BadRequestException('Invalid location');
        await c.query('INSERT INTO staff_locations VALUES($1,$2)', [staffId, l]);
      }
      await upsertStaffProfile(c, staffId, p);
      const kinds = (await c.query(`INSERT INTO staff_documents(id,staff_id,kind,mime,size_bytes,file_name,uploaded_by,uploaded_at)
        SELECT id,$2,kind,mime,size_bytes,file_name,$2,uploaded_at FROM staff_registration_documents WHERE registration_id=$1 RETURNING kind`, [regId, staffId])).rows.map(x => x.kind);
      for (const k of new Set<string>(kinds)) if (TICK[k]) await c.query(`UPDATE staff_profiles SET ${TICK[k]}=true WHERE staff_id=$1`, [staffId]);
      await c.query('UPDATE staff_profiles SET verified_at=now(), verified_by=$2 WHERE staff_id=$1', [staffId, a.id]);
      await c.query('DELETE FROM staff_registrations WHERE id=$1', [regId]); // the files now belong to the staff documents
      fresh = true;
      return { id, staffId, username, name: p.fullName, mobile: p.mobile };
    });
    let messageSent: boolean | null = null; // null = a repeated request, already handled
    if (fresh) {
      messageSent = false;
      const template = process.env.EXOTEL_STAFF_OK_TEMPLATE;
      if (template && otpEnabled()) try { await sendTemplate(r.mobile, template, [r.name.replace(/\s+/g, ' '), ...(process.env.EXOTEL_STAFF_OK_PARAMS === 'name' ? [] : [username])]); messageSent = true; } catch (e: any) { console.error('[registration] approval message not sent:', e?.message); }
    }
    return { ...r, messageSent };
  }

  /** {registrationId, reason?}. Deletes the details and papers; the person sees the reason if they come back, and may send a new form. */
  @Post('registrations/decline')
  async decline(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    admin(a);
    const regId = uuid(b.registrationId), reason = b.reason ? str(b.reason, 300) : null;
    let files: string[] = [];
    const r = await operation(a, b, 'registrationDecline', async (c, id) => {
      const g = await c.query(`UPDATE staff_registrations SET status='declined', reason=$2, details=NULL, password_hash=NULL, decided_at=now(), decided_by=$3, updated_at=now() WHERE id=$1 AND status='pending'`, [regId, reason, a.id]);
      if (!g.rowCount) throw new ConflictException('This registration is no longer waiting');
      files = (await c.query('DELETE FROM staff_registration_documents WHERE registration_id=$1 RETURNING id', [regId])).rows.map(x => x.id);
      return { id, registrationId: regId };
    });
    files.forEach(f => removeDocFile(f));
    return r;
  }
}
