// App crash / error reports (Phase 0 testing). The app saves a crash to disk when it happens and sends it on the
// next start; unexpected (non-server) errors are sent right away. Login is optional: crashes can happen before it.
// Admin / auditor see them grouped by fingerprint (same bug = same group) in Reports → App errors.
import { Body, Controller, Get, Post, Headers, Query, Req, BadRequestException, ForbiddenException, HttpException } from '@nestjs/common';
import { pool, auth, hash, num } from './core';

const cut = (v: any, max: number): string | null => (typeof v === 'string' && v.trim() ? v.trim().slice(0, max) : null);
const hits = new Map<string, { n: number; until: number }>();
/** At most 60 reports per device/IP per 10 minutes, so a crash loop can't flood the table. */
function limited(key: string): boolean {
  const now = Date.now();
  if (hits.size > 5000) for (const [k, v] of hits) if (v.until <= now) hits.delete(k);
  const cur = hits.get(key);
  const s = cur && cur.until > now ? cur : { n: 0, until: now + 600_000 };
  s.n++;
  hits.set(key, s);
  return s.n > 60;
}

@Controller()
export class ClientErrorsApi {
  @Post('client-errors')
  async report(@Headers('authorization') h: string, @Body() b: any, @Req() req: any) {
    const reports = Array.isArray(b?.reports) ? b.reports : [b];
    if (!reports.length || reports.length > 20) throw new BadRequestException('1 to 20 reports');
    const staffId = h ? await auth(h).then(a => a.id).catch(() => null) : null;
    const key = staffId || String(req.headers['x-real-ip'] || req.socket?.remoteAddress || 'unknown');
    let saved = 0;
    for (const r of reports) {
      if (limited(key)) throw new HttpException('Too many reports', 429);
      const message = cut(r?.message, 2000);
      if (!message) continue;
      const kind = r?.kind === 'crash' ? 'crash' : 'error';
      const stack = cut(r?.stack, 20000);
      // Same bug = same message head + first 3 stack frames that mention our package.
      const frames = (stack || '').split('\n').filter((l: string) => l.includes('com.iskcon.bbt')).slice(0, 3).join('|');
      const fingerprint = hash(kind + '|' + message.split('\n')[0].replace(/\d+/g, '#').slice(0, 200) + '|' + frames).slice(0, 16);
      const at = typeof r?.occurredAt === 'string' && Number.isFinite(Date.parse(r.occurredAt)) ? new Date(r.occurredAt).toISOString() : null;
      await pool.query(
        `INSERT INTO client_errors(occurred_at, staff_id, kind, fingerprint, message, stack, screen, app_version, version_code, device, android, build)
         VALUES($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12)`,
        [at, staffId, kind, fingerprint, message, stack, cut(r?.screen, 100), cut(r?.appVersion, 40),
          Number.isInteger(r?.versionCode) ? r.versionCode : null, cut(r?.device, 100), cut(r?.android, 40), cut(r?.build, 20)]);
      saved++;
    }
    return { saved };
  }

  /** Grouped: one row per bug with count, people affected, versions, first/last seen and the latest stack. */
  @Get('client-errors')
  async list(@Headers('authorization') h: string, @Query() q: any) {
    const a = await auth(h);
    if (!['super_admin', 'auditor'].includes(a.role)) throw new ForbiddenException();
    const days = Math.min(90, Math.max(1, Number.parseInt(String(q.days ?? '7'), 10) || 7));
    const rows = (await pool.query(
      `SELECT e.fingerprint, e.kind, count(*)::int AS count, count(DISTINCT e.staff_id)::int AS people,
              min(e.received_at) AS first_seen, max(e.received_at) AS last_seen,
              array_agg(DISTINCT e.app_version) FILTER (WHERE e.app_version IS NOT NULL) AS versions,
              array_agg(DISTINCT e.device) FILTER (WHERE e.device IS NOT NULL) AS devices,
              (array_agg(e.message ORDER BY e.received_at DESC))[1] AS message,
              (array_agg(e.stack ORDER BY e.received_at DESC))[1] AS stack,
              (array_agg(e.screen ORDER BY e.received_at DESC))[1] AS screen,
              (array_agg(COALESCE(p.full_name, s.display_name, s.username) ORDER BY e.received_at DESC) FILTER (WHERE s.id IS NOT NULL))[1] AS last_user
         FROM client_errors e LEFT JOIN staff s ON s.id = e.staff_id LEFT JOIN staff_profiles p ON p.staff_id = s.id
        WHERE e.received_at >= now() - make_interval(days => $1)
        GROUP BY e.fingerprint, e.kind
        ORDER BY (e.kind = 'crash') DESC, max(e.received_at) DESC LIMIT 200`, [days])).rows;
    const total = rows.reduce((t: number, r: any) => t + num(r.count), 0);
    return { days, total, crashes: rows.filter((r: any) => r.kind === 'crash').reduce((t: number, r: any) => t + num(r.count), 0), groups: rows };
  }
}
