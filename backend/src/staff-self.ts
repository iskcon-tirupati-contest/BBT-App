// A person's own profile and papers: staff keep their details up to date and upload documents; an admin checks them and
// switches on "Verified and locked". After that the sensitive details and all documents cannot be changed until the
// admin switches the lock off again. The rules are enforced here, not only in the app.
import { BadRequestException, Body, ConflictException, Controller, ForbiddenException, Get, Headers, NotFoundException, Param, Post, Res } from '@nestjs/common';
import { randomUUID } from 'node:crypto';
import { existsSync, mkdirSync, readFileSync, unlinkSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import type { PoolClient } from 'pg';
import { admin, auth, operation, pool, str, uuid, verify, hash, password } from './core';
import { profileLockChanged } from './notifications';
import { STAFF_PROFILE_COLS, StaffProfile, mapStaffRow, parseStaffProfile, upsertStaffProfile } from './staff-hr';
import { freeMobile } from './login-otp';

/** Private folder, beside the shift photos so a deploy never touches it. */
export const DOC_DIR = process.env.DOC_DIR || (process.env.PHOTO_DIR ? process.env.PHOTO_DIR.replace(/\/+$/, '') + '-documents' : join(process.cwd(), 'uploads', 'documents'));
const MAX_DOC = 2_000_000;
/** Kinds that may have several files; the others keep one, and a new upload replaces it. */
export const MANY = new Set(['certificate', 'experience', 'reference_aadhaar', 'other']);
export const MAX_MANY = 6;
const KINDS = ['photo', 'aadhaar', 'bank_passbook', 'resume', 'certificate', 'experience', 'reference_aadhaar', 'other'];
/** The old "paper received" ticks that follow the uploaded file. */
export const TICK: Record<string, string> = { photo: 'has_passport_photo', aadhaar: 'doc_aadhar', bank_passbook: 'doc_bank_passbook', resume: 'doc_resume', reference_aadhaar: 'doc_reference_aadhar' };

/** What a person may change about themselves. Role, workplace, employee code, joining date and pay stay with the admin. */
const OPEN: (keyof StaffProfile)[] = ['maritalStatus', 'dependentsCount', 'presentAddress', 'altMobile', 'bloodGroup', 'twoWheeler'];
/** Identity, login number, education, work history and references: what the admin checked against papers. */
export const LOCKED: (keyof StaffProfile)[] = ['fullName', 'dateOfBirth', 'mobile', 'qualification', 'yearOfPassing', 'university', 'grade', 'percentage',
  'specialization', 'previousCompany', 'previousDesignation', 'workExperience', 'dateOfResign', 'references'];

function sniff(buf: Buffer): string | null {
  if (buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff) return 'image/jpeg';
  if (buf.subarray(0, 8).equals(Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]))) return 'image/png';
  if (buf.subarray(0, 5).toString('latin1') === '%PDF-') return 'application/pdf';
  return null;
}
/** Checks an uploaded file {kind, file: base64, name?}. */
export function readUpload(b: any): { buf: Buffer; mime: string; name: string | null } {
  if (!KINDS.includes(b?.kind)) throw new BadRequestException('Unknown kind of document');
  if (typeof b.file !== 'string' || !b.file) throw new BadRequestException('Choose a file');
  const buf = Buffer.from(b.file.replace(/^data:[\w/+.-]+;base64,/, ''), 'base64');
  if (buf.length > MAX_DOC) throw new BadRequestException('The file is too large (2 MB at most)');
  const mime = sniff(buf);
  if (!mime) throw new BadRequestException('Only photos (JPG, PNG) and PDF files can be uploaded');
  if (b.kind === 'photo' && mime === 'application/pdf') throw new BadRequestException('The passport photo must be a picture');
  return { buf, mime, name: b.name ? str(String(b.name).replace(/[\\/\x00-\x1f]/g, ' ').slice(-120), 120) : null };
}
export function saveDocFile(id: string, buf: Buffer) {
  mkdirSync(DOC_DIR, { recursive: true, mode: 0o700 });
  writeFileSync(join(DOC_DIR, id), buf, { mode: 0o600 });
}
/** Sends the file to a reader who was already checked. */
export function sendDocFile(res: any, id: string, mime: string) {
  const f = join(DOC_DIR, id);
  if (!existsSync(f)) throw new NotFoundException('File missing');
  res.setHeader('Content-Type', mime);
  res.setHeader('Cache-Control', 'private, no-store');
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.send(readFileSync(f));
}
export function removeDocFile(id: string, dir = DOC_DIR) {
  const f = join(dir, id);
  try { if (existsSync(f)) unlinkSync(f); } catch (e: any) { console.error('[documents] file not deleted:', e?.message); }
}

const ROW = `SELECT s.id, s.username, s.display_name, s.employee_code, s.role, s.active, s.full_access,
    ARRAY(SELECT location_id FROM staff_locations WHERE staff_id=s.id) AS location_ids,
    ARRAY(SELECT l.name FROM staff_locations x JOIN locations l ON l.id=x.location_id WHERE x.staff_id=s.id ORDER BY l.name) AS location_names,
    ${STAFF_PROFILE_COLS} FROM staff s LEFT JOIN staff_profiles p ON p.staff_id=s.id WHERE s.id=$1`;

async function fullProfile(id: string) {
  const row = (await pool.query(ROW, [id])).rows[0];
  if (!row) throw new NotFoundException('Unknown employee');
  const documents = (await pool.query(`SELECT d.id, d.kind, d.mime, d.size_bytes, d.file_name, d.uploaded_at, d.uploaded_by=d.staff_id AS by_self
    FROM staff_documents d WHERE d.staff_id=$1 ORDER BY d.kind, d.uploaded_at`, [id])).rows;
  const verifiedBy = row.verified_at ? (await pool.query(`SELECT coalesce(vp.full_name, v.display_name, v.username) AS name FROM staff_profiles p
    JOIN staff v ON v.id=p.verified_by LEFT JOIN staff_profiles vp ON vp.staff_id=v.id WHERE p.staff_id=$1`, [id])).rows[0]?.name ?? null : null;
  return { profile: mapStaffRow(row), documents, verified: !!row.verified_at, verifiedAt: row.verified_at ?? null, verifiedBy };
}

/** Makes sure the profile row exists and locks it, so an upload and the admin's lock switch cannot cross. */
async function lockProfile(c: PoolClient, id: string) {
  await c.query('INSERT INTO staff_profiles(staff_id, full_name) SELECT id, coalesce(display_name, username) FROM staff WHERE id=$1 ON CONFLICT DO NOTHING', [id]);
  const r = (await c.query('SELECT verified_at FROM staff_profiles WHERE staff_id=$1 FOR UPDATE', [id])).rows[0];
  if (!r) throw new NotFoundException('Unknown employee');
  return r as { verified_at: Date | null };
}

const LOCK_MSG = 'Verified and locked. Ask the admin to unlock before changing this';

@Controller()
export class StaffSelfApi {
  @Get('me/profile')
  async mine(@Headers('authorization') h: string) { return fullProfile((await auth(h)).id); }

  /**
   * Only the fields that are sent are changed. newPassword sets the person's own password: it needs currentPassword,
   * or a login by WhatsApp code in the last 30 minutes (for people who forgot it or never had one).
   */
  @Post('me/profile')
  async saveMine(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const { currentPassword, newPassword } = b;
    const body = { ...b, currentPassword: undefined, newPassword: undefined }; // never part of the stored request
    if (newPassword !== undefined) {
      if (typeof newPassword !== 'string' || newPassword.trim() !== newPassword || newPassword.length < 8 || newPassword.length > 256)
        throw new BadRequestException('The new password needs at least 8 characters, without a space at the start or end');
    }
    return operation(a, body, 'meProfile', async (c, id) => {
      const { verified_at } = await lockProfile(c, a.id);
      const row = (await c.query(ROW, [a.id])).rows[0];
      const m: any = mapStaffRow(row);
      const cur = parseStaffProfile({
        fullName: m.full_name, maritalStatus: m.marital_status, dependentsCount: m.dependents_count, presentAddress: m.present_address, dateOfBirth: m.date_of_birth,
        mobile: m.mobile, altMobile: m.alt_mobile, bloodGroup: m.blood_group, twoWheeler: m.two_wheeler, qualification: m.qualification, yearOfPassing: m.year_of_passing,
        university: m.university, grade: m.grade, percentage: m.percentage, specialization: m.specialization, previousCompany: m.previous_company,
        previousDesignation: m.previous_designation, workExperience: m.work_experience, dateOfResign: m.date_of_resign, references: m.references, dateOfJoining: m.date_of_joining,
      });
      const sent = parseStaffProfile({ ...b, displayName: undefined });
      const next: any = { ...cur };
      for (const k of [...OPEN, ...LOCKED]) {
        if (!(k in b) || JSON.stringify(sent[k]) === JSON.stringify(cur[k])) continue;
        if (verified_at && LOCKED.includes(k)) throw new ConflictException(LOCK_MSG);
        next[k] = sent[k];
      }
      // Changing only the password must work before the profile is filled in.
      const onlyPassword = newPassword !== undefined && ![...OPEN, ...LOCKED].some(k => k in b);
      if (!onlyPassword && !next.fullName) throw new BadRequestException('Full name is required');
      if (next.mobile !== cur.mobile) {
        next.mobile = await freeMobile(c, next.mobile, a.id, a.role === 'super_admin');
      }
      // Both can be used to log in, so an unlocked phone must not be enough to take over the admin account.
      const newMobile = a.role === 'super_admin' && next.mobile !== cur.mobile;
      if (newMobile || newPassword !== undefined) {
        const p = (await c.query('SELECT password_hash FROM staff WHERE id=$1', [a.id])).rows[0];
        const fresh = !newMobile && (await c.query("SELECT 1 FROM sessions WHERE token_hash=$1 AND code_login_at>now()-interval '30 minutes'", [hash(h.slice(7))])).rowCount;
        if (typeof currentPassword === 'string' && currentPassword ? !verify(currentPassword, p.password_hash) : !fresh)
          throw new BadRequestException(currentPassword ? 'The current password is not right' : `Type your current password to change the ${newMobile ? 'mobile number' : 'password'}.${newMobile ? '' : ' Forgot it? Log out, log in with a WhatsApp code and set a new one'}`);
      }
      if (newPassword !== undefined) {
        await c.query('UPDATE staff SET password_hash=$2 WHERE id=$1', [a.id, password(newPassword)]);
        await c.query('DELETE FROM sessions WHERE staff_id=$1 AND token_hash<>$2', [a.id, hash(h.slice(7))]); // other phones log in again
        await c.query('DELETE FROM push_devices WHERE staff_id=$1 AND session_hash<>$2', [a.id, hash(h.slice(7))]);
      }
      if (onlyPassword) return { id, displayName: (await c.query('SELECT coalesce(display_name, username) AS n FROM staff WHERE id=$1', [a.id])).rows[0].n };
      await upsertStaffProfile(c, a.id, next);
      await c.query('UPDATE staff SET display_name=$2 WHERE id=$1', [a.id, next.fullName]);
      return { id, displayName: next.fullName };
    });
  }

  @Get('staff/:id/profile')
  async one(@Headers('authorization') h: string, @Param('id') raw: string) {
    admin(await auth(h));
    return fullProfile(uuid(raw));
  }

  /** The admin's one switch per person: {staffId, verified: true | false}. */
  @Post('staff/verify')
  async setVerified(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    admin(a);
    const staffId = uuid(b.staffId);
    if (typeof b.verified !== 'boolean') throw new BadRequestException('verified required');
    return operation(a, b, 'staffVerify', async (c, id) => {
      if (!(await c.query("SELECT 1 FROM staff WHERE id=$1 AND role<>'super_admin'", [staffId])).rowCount) throw new BadRequestException('Invalid employee');
      await lockProfile(c, staffId);
      await c.query('UPDATE staff_profiles SET verified_at=CASE WHEN $2 THEN now() END, verified_by=CASE WHEN $2 THEN $3::uuid END WHERE staff_id=$1', [staffId, b.verified, a.id]);
      await profileLockChanged(c, a.id, staffId, b.verified);
      return { id, staffId, verified: b.verified };
    });
  }

  /** {kind, file: base64 JPEG / PNG / PDF, name?, staffId?}. Without staffId it is the person's own document. */
  @Post('staff/documents')
  async upload(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const staffId = b.staffId ? uuid(b.staffId) : a.id;
    if (staffId !== a.id) admin(a);
    const { buf, mime, name } = readUpload(b);
    const body = { ...b, file: undefined, fileLen: b.file.length };
    const docId = randomUUID();
    let replaced: string[] = [], wrote = false;
    try {
      const r = await operation(a, body, 'staffDocument', async (c, id) => {
        const { verified_at } = await lockProfile(c, staffId);
        if (verified_at) throw new ConflictException(LOCK_MSG);
        if (MANY.has(b.kind)) {
          const n = (await c.query('SELECT count(*)::int AS n FROM staff_documents WHERE staff_id=$1 AND kind=$2', [staffId, b.kind])).rows[0].n;
          if (n >= MAX_MANY) throw new BadRequestException(`At most ${MAX_MANY} files of this kind. Remove one first`);
        } else replaced = (await c.query('DELETE FROM staff_documents WHERE staff_id=$1 AND kind=$2 RETURNING id', [staffId, b.kind])).rows.map(x => x.id);
        await c.query('INSERT INTO staff_documents(id,staff_id,kind,mime,size_bytes,file_name,uploaded_by) VALUES($1,$2,$3,$4,$5,$6,$7)', [docId, staffId, b.kind, mime, buf.length, name, a.id]);
        if (TICK[b.kind]) await c.query(`UPDATE staff_profiles SET ${TICK[b.kind]}=true WHERE staff_id=$1`, [staffId]);
        wrote = true;
        saveDocFile(docId, buf);
        return { id, documentId: docId };
      });
      for (const old of replaced) removeDocFile(old);
      return r;
    } catch (e) {
      if (wrote) removeDocFile(docId); // rolled back: leave no stray file
      throw e;
    }
  }

  @Post('staff/documents/remove')
  async remove(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const docId = uuid(b.documentId);
    const r = await operation(a, b, 'staffDocumentRemove', async (c, id) => {
      const d = (await c.query('SELECT staff_id, kind FROM staff_documents WHERE id=$1', [docId])).rows[0];
      if (!d || (d.staff_id !== a.id && a.role !== 'super_admin')) throw new NotFoundException('Unknown document');
      if ((await lockProfile(c, d.staff_id)).verified_at) throw new ConflictException(LOCK_MSG);
      await c.query('DELETE FROM staff_documents WHERE id=$1', [docId]);
      if (TICK[d.kind]) await c.query(`UPDATE staff_profiles SET ${TICK[d.kind]}=EXISTS(SELECT 1 FROM staff_documents WHERE staff_id=$1 AND kind=$2) WHERE staff_id=$1`, [d.staff_id, d.kind]);
      return { id, documentId: docId };
    });
    removeDocFile(docId);
    return r;
  }

  /** The file. Only the person themselves and the super admin. */
  @Get('staff/documents/:id')
  async file(@Headers('authorization') h: string, @Param('id') raw: string, @Res() res: any) {
    const a = await auth(h);
    const id = uuid(raw);
    const d = (await pool.query('SELECT staff_id, mime FROM staff_documents WHERE id=$1', [id])).rows[0];
    if (!d) throw new NotFoundException('Unknown document');
    if (d.staff_id !== a.id && a.role !== 'super_admin') throw new ForbiddenException();
    sendDocFile(res, id, d.mime);
  }
}
