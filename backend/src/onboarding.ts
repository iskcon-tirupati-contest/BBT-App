// Onboarding at scale: bulk barcode linking (catalogue has no ISBNs), barcode coverage, and bulk staff creation.
import { Body, Controller, Get, Post, Headers, BadRequestException, ForbiddenException, NotFoundException } from '@nestjs/common';
import { pool, auth, admin, operation, password } from './core';
import { BOOK_BY_CODE, barcodeCandidates, normalizeCode } from './checkout';

const MAX_BARCODE_ROWS = 5000;
const MAX_STAFF_ROWS = 200;
const ROLES = ['godown_manager', 'stall_manager', 'allocation_manager', 'seller', 'auditor', 'bbt_admin'];

const cell = (v: any, max = 200): string => (typeof v === 'string' ? v.trim() : v === undefined || v === null ? '' : String(v).trim()).slice(0, max + 1);

@Controller()
export class OnboardingApi {
  /**
   * Link many barcodes at once: [{sku, code}]. Each row is applied independently; rows that cannot be
   * linked are reported back (unknown SKU, bad code, code already on another book) without blocking the rest.
   */
  @Post('barcodes/import')
  async importBarcodes(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    admin(a);
    if (!Array.isArray(b.rows) || !b.rows.length || b.rows.length > MAX_BARCODE_ROWS) throw new BadRequestException(`rows must have 1-${MAX_BARCODE_ROWS} entries`);
    return operation(a, b, 'barcodeImport', async (c, id) => {
      let linked = 0, already = 0;
      const skipped: { line: number; sku: string; code: string; reason: string }[] = [];
      for (let i = 0; i < b.rows.length; i++) {
        const sku = cell(b.rows[i]?.sku), raw = cell(b.rows[i]?.code, 64);
        const skip = (reason: string) => skipped.push({ line: i + 1, sku, code: raw, reason });
        if (!sku) { skip('SKU missing'); continue; }
        let code: string;
        try { code = normalizeCode(raw); } catch { skip('Invalid barcode'); continue; }
        const book = (await c.query('SELECT id FROM books WHERE sku=$1 AND active', [sku])).rows[0];
        if (!book) { skip('Unknown SKU'); continue; }
        const taken = (await c.query(BOOK_BY_CODE + ' ORDER BY (book_id=$2) ASC LIMIT 1', [barcodeCandidates(code), book.id])).rows[0];
        if (taken && taken.book_id !== book.id) { skip(`Already linked to ${taken.title} (${taken.sku})`); continue; }
        if (taken) { already++; continue; }
        await c.query('INSERT INTO book_barcodes(code,book_id,created_by) VALUES($1,$2,$3)', [code, book.id, a.id]);
        linked++;
      }
      return { id, linked, already, skipped };
    });
  }

  /** Remove a wrongly linked barcode (admin or godown keeper). Catalogue ISBNs are not affected. */
  /** Admin and godown keeper: any link. Everyone else: only a link they made themselves in the last 30 minutes (a wrong tap). */
  @Post('barcodes/unlink')
  async unlink(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const any = ['super_admin', 'godown_manager'].includes(a.role);
    const code = normalizeCode(b.code);
    return operation(a, b, 'barcodeUnlink', async (c, id) => {
      if (!any && !(await c.query(`SELECT 1 FROM book_barcodes WHERE code = ANY($1::text[]) AND created_by=$2 AND created_at > now() - interval '30 minutes'`, [barcodeCandidates(code), a.id])).rowCount) throw new ForbiddenException();
      const r = (await c.query('DELETE FROM book_barcodes WHERE code = ANY($1::text[]) RETURNING code, book_id', [barcodeCandidates(code)])).rows;
      if (!r.length) throw new NotFoundException('Barcode is not linked (or comes from the catalogue ISBN)');
      return { id, removed: r.map((x: any) => x.code), bookId: r[0].book_id };
    });
  }

  /** Who linked what lately, newest first, so a wrong link can be seen and undone. */
  @Get('barcodes/recent')
  async recent(@Headers('authorization') h: string) {
    const a = await auth(h);
    if (!['super_admin', 'auditor', 'godown_manager'].includes(a.role)) throw new ForbiddenException();
    return (await pool.query(`SELECT x.code, x.created_at, b.id AS book_id, b.title, b.language, s.role AS by_role, coalesce(p.full_name,s.display_name,s.username) AS by_name
      FROM book_barcodes x JOIN books b ON b.id=x.book_id JOIN staff s ON s.id=x.created_by LEFT JOIN staff_profiles p ON p.staff_id=s.id
      ORDER BY x.created_at DESC, x.code LIMIT 100`)).rows;
  }

  /** How much of the stocked catalogue can be scanned, and which stocked titles still need a barcode. */
  @Get('barcodes/coverage')
  async coverage(@Headers('authorization') h: string) {
    const a = await auth(h);
    if (!['super_admin', 'auditor', 'godown_manager'].includes(a.role)) throw new ForbiddenException();
    const HAS_CODE = `(EXISTS(SELECT 1 FROM book_barcodes bc WHERE bc.book_id=b.id) OR COALESCE(b.isbn,'')<>'')`;
    const t = (await pool.query(`SELECT count(*)::int AS books, count(*) FILTER (WHERE ${HAS_CODE})::int AS with_code,
        count(*) FILTER (WHERE EXISTS(SELECT 1 FROM stock s WHERE s.book_id=b.id AND s.quantity>0))::int AS stocked,
        count(*) FILTER (WHERE ${HAS_CODE} AND EXISTS(SELECT 1 FROM stock s WHERE s.book_id=b.id AND s.quantity>0))::int AS stocked_with_code
      FROM books b WHERE b.active`)).rows[0];
    const missing = (await pool.query(`SELECT b.id AS book_id, b.title, b.language, b.sku, SUM(s.quantity)::int AS units
      FROM books b JOIN stock s ON s.book_id=b.id AND s.quantity>0
      WHERE b.active AND NOT ${HAS_CODE} GROUP BY b.id ORDER BY units DESC, b.title LIMIT 300`)).rows;
    return { ...t, missing };
  }

  /**
   * Create many staff at once. Rows: {username, password, role, displayName?, employeeCode?, locations: "GT;BBT MAIN" | [names]}.
   * Everything is validated first; if any row is wrong nothing is created and every problem is returned.
   */
  @Post('staff/import')
  async importStaff(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    admin(a);
    if (!Array.isArray(b.rows) || !b.rows.length || b.rows.length > MAX_STAFF_ROWS) throw new BadRequestException(`rows must have 1-${MAX_STAFF_ROWS} entries`);
    return operation(a, b, 'staffImport', async (c, id) => {
      const locs = (await c.query('SELECT id, lower(name) AS name FROM locations WHERE active')).rows;
      const byName = new Map<string, string>(locs.map((l: any) => [l.name, l.id]));
      const errors: { line: number; username: string; reason: string }[] = [];
      const seenUser = new Set<string>(), seenCode = new Set<string>();
      const valid: { line: number; username: string; pass: string; role: string; display: string | null; code: string | null; locationIds: string[] }[] = [];
      for (let i = 0; i < b.rows.length; i++) {
        const r = b.rows[i] || {};
        const username = cell(r.username, 100), pass = typeof r.password === 'string' ? r.password : '';
        const role = cell(r.role).toLowerCase() === 'staff' ? 'seller' : cell(r.role).toLowerCase();
        const display = cell(r.displayName, 120) || null, code = cell(r.employeeCode, 40) || null;
        const names = (Array.isArray(r.locations) ? r.locations : cell(r.locations, 2000).split(/[;|]/)).map((x: any) => cell(x).toLowerCase()).filter(Boolean);
        const problems: string[] = [];
        if (!/^[A-Za-z0-9_.-]{3,100}$/.test(username)) problems.push('username must be 3-100 letters, digits, _ . -');
        else if (seenUser.has(username.toLowerCase())) problems.push('username repeated in file');
        if (pass.length < 8 || pass.length > 256) problems.push('password must be 8+ characters');
        if (!ROLES.includes(role)) problems.push(`role must be one of ${ROLES.join(', ')}`);
        if (display && display.length > 120) problems.push('display name too long');
        if (code && seenCode.has(code.toLowerCase())) problems.push('employee code repeated in file');
        const locationIds: string[] = [];
        for (const n of names) { const lid = byName.get(n); if (lid) locationIds.push(lid); else problems.push(`unknown location "${n}"`); }
        if (!['auditor', 'allocation_manager'].includes(role) && !locationIds.length && !problems.some(p => p.startsWith('unknown location'))) problems.push('at least one location required');
        seenUser.add(username.toLowerCase());
        if (code) seenCode.add(code.toLowerCase());
        if (problems.length) errors.push({ line: i + 1, username, reason: problems.join('; ') });
        else valid.push({ line: i + 1, username, pass, role, display, code, locationIds: [...new Set(locationIds)] });
      }
      const users = valid.map(v => v.username.toLowerCase());
      const codes = valid.map(v => v.code).filter(Boolean) as string[];
      for (const r of (await c.query('SELECT username FROM staff WHERE lower(username) = ANY($1::text[])', [users])).rows)
        errors.push({ line: valid.find(v => v.username.toLowerCase() === r.username.toLowerCase())?.line ?? 0, username: r.username, reason: 'username already exists' });
      for (const r of (await c.query('SELECT employee_code FROM staff WHERE employee_code = ANY($1::text[])', [codes])).rows)
        { const v = valid.find(x => x.code === r.employee_code); errors.push({ line: v?.line ?? 0, username: v?.username ?? '', reason: `employee code ${r.employee_code} already exists` }); }
      if (errors.length) return { id, ok: false, created: [], errors: errors.sort((x, y) => x.line - y.line) };

      const created = [];
      for (const v of valid) {
        const s = (await c.query('INSERT INTO staff(username,password_hash,role,display_name,employee_code) VALUES($1,$2,$3,$4,$5) RETURNING id',
          [v.username, password(v.pass), v.role, v.display, v.code])).rows[0];
        for (const l of v.locationIds) await c.query('INSERT INTO staff_locations VALUES($1,$2)', [s.id, l]);
        await c.query('INSERT INTO staff_profiles(staff_id, full_name) VALUES($1,$2) ON CONFLICT DO NOTHING', [s.id, v.display || v.username]);
        created.push({ id: s.id, username: v.username, role: v.role, locations: v.locationIds.length });
      }
      return { id, ok: true, created, errors: [] };
    });
  }
}

