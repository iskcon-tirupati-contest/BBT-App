// App notifications. An action writes its messages in its own transaction; they show under the bell in the app, and a
// sender passes them on to the person's phones through Firebase Cloud Messaging a few seconds later.
//
// Settings: FCM_KEY_FILE = path of the Firebase service account key (JSON). Without it only the list in the app works.
// A problem with a notification never stops the action itself (see quietly).
import { BadRequestException, Body, Controller, Get, Headers, Post } from '@nestjs/common';
import { createSign } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { admin, auth, hash, num, pool, str, tx } from './core';
import type { Actor, PoolClient } from './core';

type Message = { kind: string; title: string; body: string; target: string; ref?: string; once?: string; quiet?: boolean };

const KEEP_DAYS = 60;
const DAY_END = "((s.business_date + time '23:59') AT TIME ZONE 'Asia/Kolkata')";
const IST = { timeZone: 'Asia/Kolkata' } as const;
const clock = (t: any) => new Date(t).toLocaleTimeString('en-IN', { ...IST, hour: 'numeric', minute: '2-digit' }).toUpperCase();
const dayName = (t: any) => new Date(t).toLocaleDateString('en-IN', { ...IST, weekday: 'short', day: 'numeric', month: 'short' });
const books = (n: any) => `${num(n)} ${num(n) === 1 ? 'book' : 'books'}`;

// ---------- writing ----------

async function quietly(c: PoolClient, what: string, f: () => Promise<void>) {
  await c.query('SAVEPOINT note');
  try { await f(); await c.query('RELEASE SAVEPOINT note'); }
  catch (e: any) { await c.query('ROLLBACK TO SAVEPOINT note'); console.error(`[notify] ${what}:`, e?.message); }
}

/** Only active people, each once, never the person who did it. */
async function tell(c: PoolClient, people: string[], by: string | null, m: Message) {
  const to = [...new Set(people)].filter(p => p && p !== by);
  if (!to.length) return;
  await c.query(`INSERT INTO notifications(staff_id,kind,title,body,target,ref,once,pushed_at)
    SELECT id,$2,$3,$4,$5,$6,$7,CASE WHEN $8 THEN now() END FROM staff WHERE id = ANY($1::uuid[]) AND active ON CONFLICT DO NOTHING`,
    [to, m.kind, m.title.slice(0, 120), m.body.slice(0, 400), m.target, m.ref ?? null, m.once ?? null, m.quiet === true]);
}
const ids = (r: { rows: any[] }): string[] => r.rows.map(x => x.id);
const admins = async (c: PoolClient) => ids(await c.query("SELECT id FROM staff WHERE active AND (role='super_admin' OR full_access)"));
/** The people who follow the day's work: super admins, people with full access and godown managers. */
const leaders = async (c: PoolClient) => ids(await c.query("SELECT id FROM staff WHERE active AND (role IN ('super_admin','godown_manager') OR full_access)"));
const rupees = (paise: any) => '₹' + (num(paise) / 100).toLocaleString('en-IN', { maximumFractionDigits: 2 });
const span = (min: any) => [Math.floor(num(min) / 60) && `${Math.floor(num(min) / 60)} h`, num(min) % 60 && `${num(min) % 60} min`].filter(Boolean).join(' ');
const WHO = 'coalesce(p.full_name, w.display_name, w.username)';
const placed = async (c: PoolClient, locationId: string, role: string) =>
  ids(await c.query('SELECT s.id FROM staff s JOIN staff_locations l ON l.staff_id=s.id WHERE s.active AND s.role=$2 AND l.location_id=$1', [locationId, role]));

/** Someone was put on a shift or taken off it. A change that is undone before it was sent leaves nothing. */
export const shiftMembersChanged = (c: PoolClient, by: string, shiftId: string, before: string[], after: string[]) => quietly(c, 'shift change', async () => {
  const s = (await c.query("SELECT s.starts_at, s.ends_at, s.ends_at>now() AS ahead, l.name FROM shifts s JOIN locations l ON l.id=s.location_id WHERE s.id=$1", [shiftId])).rows[0];
  if (!s?.ahead) return;
  const when = `${dayName(s.starts_at)}, ${clock(s.starts_at)} to ${clock(s.ends_at)}`;
  const change = async (people: string[], title: string, body: string) => {
    for (const p of people) {
      const undone = (await c.query("DELETE FROM notifications WHERE staff_id=$1 AND kind='shift' AND ref=$2 AND pushed_at IS NULL AND read_at IS NULL AND title<>$3", [p, shiftId, title])).rowCount;
      if (!undone) await tell(c, [p], by, { kind: 'shift', title, body, target: 'home', ref: shiftId });
    }
  };
  await change(after.filter(p => !before.includes(p)), 'New shift for you', `${s.name}: ${when}`);
  await change(before.filter(p => !after.includes(p)), 'Shift cancelled', `You are no longer on ${s.name}: ${when}`);
});

/** Every sale at a stall (the online shop tells the admin itself when an order is paid). */
export const saleMade = (c: PoolClient, by: string, saleId: string) => quietly(c, 'sale', async () => {
  const s = (await c.query(`SELECT l.name, s.payment_method AS method, w.username, ${WHO} AS seller, (SELECT sum(amount_paise) FROM sale_payments WHERE sale_id=s.id) AS paise,
      (SELECT sum(quantity) FROM sale_lines WHERE sale_id=s.id) AS units
    FROM sales s JOIN locations l ON l.id=s.location_id JOIN staff w ON w.id=s.seller_id LEFT JOIN staff_profiles p ON p.staff_id=w.id WHERE s.id=$1`, [saleId])).rows[0];
  if (s.username === 'online_shop') return;
  const how: Record<string, string> = { cash: 'cash', upi: 'UPI', mixed: 'cash and UPI', emi: 'EMI' };
  await tell(c, await leaders(c), by, { kind: 'sale', title: `Sale at ${s.name}: ${rupees(s.paise)}`, body: `${books(s.units)}, ${how[s.method] ?? s.method}, by ${s.seller}`, target: 'reports' });
});

export const stallOpened = (c: PoolClient, by: string, shiftId: string) => quietly(c, 'stall opened', async () => {
  const s = (await c.query(`SELECT l.name, ${WHO} AS who FROM shifts s JOIN locations l ON l.id=s.location_id, staff w LEFT JOIN staff_profiles p ON p.staff_id=w.id WHERE s.id=$1 AND w.id=$2`, [shiftId, by])).rows[0];
  await tell(c, await leaders(c), by, { kind: 'stall', title: `${s.name} is open`, body: `Opened by ${s.who} at ${clock(Date.now())}`, target: 'shifts' });
});

const EXTENSION = `SELECT e.*, l.name, s.ends_at, ${WHO} AS who FROM shift_extensions e JOIN shifts s ON s.id=e.shift_id JOIN locations l ON l.id=s.location_id
  JOIN staff w ON w.id=e.staff_id LEFT JOIN staff_profiles p ON p.staff_id=w.id WHERE e.id=$1`;
export const extensionAsked = (c: PoolClient, by: string, id: string) => quietly(c, 'extension', async () => {
  const e = (await c.query(EXTENSION, [id])).rows[0];
  await tell(c, await leaders(c), by, { kind: 'extension', title: `${e.who} asks for ${span(e.minutes)} more`, body: `${e.name}, shift until ${clock(e.ends_at)}${e.reason ? `. ${e.reason}` : ''}`, target: 'shifts' });
});
export const extensionDecided = (c: PoolClient, by: string, id: string) => quietly(c, 'extension decision', async () => {
  const e = (await c.query(EXTENSION, [id])).rows[0], yes = e.status === 'approved';
  const until = new Date(new Date(e.ends_at).getTime() + e.minutes * 60000);
  await tell(c, [e.staff_id], by, { kind: 'extension', title: yes ? `Extra time approved: ${span(e.minutes)}` : 'Extra time not approved', body: `${e.name}: ${yes ? `you can work until ${clock(until)}` : `your shift ends at ${clock(e.ends_at)}`}${e.note ? `. ${e.note}` : ''}`, target: 'home' });
  await tell(c, (await leaders(c)).filter(x => x !== e.staff_id), by, { kind: 'extension', title: `${e.who}: extra time ${yes ? 'approved' : 'declined'}`, body: `${e.name}, ${span(e.minutes)}`, target: 'shifts' });
});

/** Called when a stall's shift closed: the day's result, and whether there are books to pack for the next day. */
export const stallClosed = (c: PoolClient, by: string | null, shiftId: string, auto: boolean) => quietly(c, 'stall closed', async () => {
  const l = (await c.query(`SELECT l.name, coalesce(k.expected_cash_paise,0)+coalesce(k.expected_upi_paise,0) AS paise,
      (SELECT coalesce(sum(x.quantity),0) FROM live_sales v JOIN sale_lines x ON x.sale_id=v.id WHERE v.shift_id=s.id) AS units,
      EXISTS(SELECT 1 FROM restocks r WHERE r.location_id=s.location_id AND r.status='pending' AND r.updated_at=now()) AS pack
    FROM shifts s JOIN locations l ON l.id=s.location_id LEFT JOIN shift_closings k ON k.shift_id=s.id WHERE s.id=$1`, [shiftId])).rows[0];
  // The automatic closing at 23:59 does not ring phones at midnight; it is only listed.
  await tell(c, await leaders(c), by, { kind: 'restock', title: `${l.name} is closed`, body: `${books(l.units)} sold, ${rupees(l.paise)}.${l.pack ? ' Books to pack for this stall are ready to check.' : ''}`, target: l.pack ? 'restock' : 'shifts', quiet: auto });
});

const TRANSFER = `SELECT t.*, a.name AS from_name, a.kind AS from_kind, b.name AS to_name, b.kind AS to_kind,
  (SELECT sum(dispatched) FROM transfer_lines x WHERE x.transfer_id=t.id) AS units FROM transfers t
  JOIN locations a ON a.id=t.source_id JOIN locations b ON b.id=t.destination_id WHERE t.id=$1`;

export const transferSent = (c: PoolClient, by: string, id: string) => quietly(c, 'transfer sent', async () => {
  const t = (await c.query(TRANSFER, [id])).rows[0];
  const what = `${books(t.units)}, challan ${num(t.challan_no)}`;
  if (t.from_kind === 'godown') await tell(c, await placed(c, t.source_id, 'godown_manager'), by, { kind: 'pack', title: `Pack books for ${t.to_name}`, body: what, target: 'challans' });
  if (t.to_kind === 'godown') await tell(c, await placed(c, t.destination_id, 'godown_manager'), by, { kind: 'incoming', title: `Books are coming from ${t.from_name}`, body: what, target: 'challans' });
  else {
    const team = ids(await c.query(`SELECT m.staff_id AS id FROM shifts s JOIN shift_members m ON m.shift_id=s.id WHERE s.location_id=$1 AND s.status<>'cancelled'
      AND s.business_date BETWEEN (now() AT TIME ZONE 'Asia/Kolkata')::date AND (now() AT TIME ZONE 'Asia/Kolkata')::date+1`, [t.destination_id]));
    await tell(c, [...team, ...await placed(c, t.destination_id, 'stall_manager')], by,
      { kind: 'incoming', title: `Books sent to ${t.to_name}`, body: `${what}. Count them when they arrive, then approve or raise a ticket.`, target: 'stock' });
  }
});

/** A seller asks for books before the day's restock. */
export const stockAsked = (c: PoolClient, by: string, locationId: string, lines: { title: string; language: string; quantity: number; left: number }[]) => quietly(c, 'stock asked', async () => {
  const l = (await c.query(`SELECT l.name, ${WHO} AS who FROM locations l, staff w LEFT JOIN staff_profiles p ON p.staff_id=w.id WHERE l.id=$1 AND w.id=$2`, [locationId, by])).rows[0];
  await tell(c, await leaders(c), by, { kind: 'restock', title: `${l.name} asks for ${books(lines.reduce((n, x) => n + x.quantity, 0))}`,
    body: `${lines.map(x => `${x.title} (${x.language}) ${x.quantity}, ${x.left} left`).join('; ')}. Asked by ${l.who}.`, target: 'restock' });
});

/** The challan is finished: the godown that sent it hears the result, the admin only hears about a ticket. */
export const transferDone = (c: PoolClient, by: string, id: string, missing = 0, damaged = 0, ticket = true) => quietly(c, 'transfer done', async () => {
  const t = (await c.query(TRANSFER, [id])).rows[0];
  const problem = [missing && `${missing} missing`, damaged && `${damaged} damaged`].filter(Boolean).join(', ');
  if (t.from_kind === 'godown') await tell(c, await placed(c, t.source_id, 'godown_manager'), by,
    { kind: 'delivered', title: `${t.to_name} checked challan ${num(t.challan_no)}`, body: problem || `${books(t.units)} received.`, target: 'challans' });
  if (problem) await tell(c, await admins(c), by, { kind: 'ticket', title: ticket ? `Ticket from ${t.to_name}` : `${t.to_name} closed a challan with missing books`, body: `Challan ${num(t.challan_no)}: ${problem}.`, target: ticket ? 'restock' : 'challans' });
});

export const ticketResolved = (c: PoolClient, by: string, ticketId: string) => quietly(c, 'ticket resolved', async () => {
  const k = (await c.query('SELECT k.raised_by, k.resolution, k.resolve_note, t.challan_no, l.kind FROM stock_tickets k JOIN transfers t ON t.id=k.transfer_id JOIN locations l ON l.id=k.location_id WHERE k.id=$1', [ticketId])).rows[0];
  const how: Record<string, string> = { godown: 'The missing books went back to the godown.', stall: 'The missing books were added to your stock.', lost: 'The missing books were written off.' };
  await tell(c, [k.raised_by], by, { kind: 'ticket', title: `Your ticket for challan ${num(k.challan_no)} is answered`, body: k.resolve_note || how[k.resolution] || 'Resolved.', target: k.kind === 'godown' ? 'challans' : 'stock' });
});

export const orderSubmitted = (c: PoolClient, by: string, poId: string) => quietly(c, 'purchase order', async () => {
  const p = (await c.query('SELECT p.po_no, s.name FROM purchase_orders p JOIN suppliers s ON s.id=p.supplier_id WHERE p.id=$1', [poId])).rows[0];
  await tell(c, await leaders(c), by, { kind: 'purchase', title: 'Purchase order to approve', body: `Order ${num(p.po_no)} for ${p.name}`, target: 'purchases' });
});
export const orderDecided = (c: PoolClient, by: string, poId: string) => quietly(c, 'purchase decision', async () => {
  const p = (await c.query('SELECT p.po_no, p.status, p.submitted_by, p.decision_note, s.name FROM purchase_orders p JOIN suppliers s ON s.id=p.supplier_id WHERE p.id=$1', [poId])).rows[0];
  await tell(c, [p.submitted_by], by, { kind: 'purchase', title: `Order ${num(p.po_no)} is ${p.status === 'approved' ? 'approved' : 'sent back'}`, body: p.decision_note || p.name, target: 'purchases' });
  await tell(c, (await leaders(c)).filter(x => x !== p.submitted_by), by, { kind: 'purchase', title: `Order ${num(p.po_no)} is ${p.status === 'approved' ? 'approved' : 'sent back'}`, body: p.name, target: 'purchases' });
});

export const onlineOrderPaid = (c: PoolClient, orderId: string) => quietly(c, 'online order', async () => {
  const o = (await c.query('SELECT order_no, status, (SELECT sum(quantity) FROM shop_order_lines WHERE order_id=o.id) AS units FROM shop_orders o WHERE id=$1', [orderId])).rows[0];
  const check = o.status !== 'paid';
  await tell(c, await admins(c), null, { kind: 'online', title: check ? 'Online order needs your check' : 'New online order', body: `${o.order_no}: ${books(o.units)}`, target: 'orders' });
});

export const registrationSent = (c: PoolClient, name: string) => quietly(c, 'registration', async () =>
  tell(c, await admins(c), null, { kind: 'registration', title: 'New staff registration', body: `${name} is waiting for your approval`, target: 'approvals' }));

export const profileLockChanged = (c: PoolClient, by: string, staffId: string, verified: boolean) => quietly(c, 'profile', async () =>
  tell(c, [staffId], by, { kind: 'profile', title: verified ? 'Your profile is verified' : 'Your profile is unlocked', body: verified ? 'The admin has checked your details.' : 'You can change your details and documents now.', target: 'profile' }));

export const salaryPaid = (c: PoolClient, by: string, people: string[], month: string) => quietly(c, 'salary', async () => {
  const name = new Date(month + '-15T00:00:00Z').toLocaleDateString('en-IN', { month: 'long', year: 'numeric' });
  await tell(c, people, by, { kind: 'pay', title: 'Salary and incentive paid', body: `${name}: see your payslip`, target: 'pay' });
});

// ---------- reminders (every minute) ----------

export async function sendReminders() {
  await tx(async c => {
    const people = async (sql: string, m: (r: any) => Message) => { for (const r of (await c.query(sql)).rows) await tell(c, [r.id], null, m(r)); };
    const approved = `coalesce((SELECT sum(e.minutes) FROM shift_extensions e WHERE e.shift_id=s.id AND e.staff_id=m.staff_id AND e.status='approved'),0)::int`;
    const MEMBER = `SELECT m.staff_id AS id, s.id AS shift, s.starts_at, s.ends_at, l.name FROM shifts s JOIN shift_members m ON m.shift_id=s.id
      JOIN locations l ON l.id=s.location_id LEFT JOIN shift_attendance a ON a.shift_id=s.id AND a.staff_id=m.staff_id WHERE s.status IN ('scheduled','open')`;
    await people(`${MEMBER} AND a.staff_id IS NULL AND s.starts_at>now() AND s.starts_at<=now()+interval '30 minutes'`,
      r => ({ kind: 'reminder', title: `Your shift starts at ${clock(r.starts_at)}`, body: `${r.name}. Tap Open Shift when you are at the stall.`, target: 'home', once: 'start:' + r.shift }));
    await people(`${MEMBER} AND a.staff_id IS NULL AND now()<s.ends_at AND s.starts_at BETWEEN now()-interval '2 hours' AND now()-interval '15 minutes'`,
      r => ({ kind: 'reminder', title: 'Your shift has started', body: `${r.name} from ${clock(r.starts_at)}. Tap Open Shift now, or you are marked absent.`, target: 'home', once: 'late:' + r.shift }));
    await people(`${MEMBER} AND a.checkout_at IS NULL AND NOT a.auto_closed AND s.ends_at + make_interval(mins => ${approved}) BETWEEN now()-interval '2 hours' AND now()`,
      r => ({ kind: 'reminder', title: 'Your shift is over', body: `${r.name}: tap Close Shift before you leave.`, target: 'home', once: 'end:' + r.shift }));
    await people(`${MEMBER} AND a.checkout_at IS NULL AND NOT a.auto_closed AND s.ends_at<now()-interval '30 minutes' AND now() BETWEEN ${DAY_END}-interval '45 minutes' AND ${DAY_END}`,
      r => ({ kind: 'reminder', title: 'Close your shift now', body: `${r.name}: after 11:59 PM this day counts as absent.`, target: 'home', once: 'last:' + r.shift }));
    // Nobody opened the stall 15 minutes after the start: the admin should know.
    const late = (await c.query(`SELECT s.id, s.starts_at, l.name, (SELECT string_agg(COALESCE(p.full_name,w.display_name,w.username), ', ' ORDER BY w.username) FROM shift_members m
        JOIN staff w ON w.id=m.staff_id LEFT JOIN staff_profiles p ON p.staff_id=w.id WHERE m.shift_id=s.id) AS team
      FROM shifts s JOIN locations l ON l.id=s.location_id WHERE s.status='scheduled' AND now()<s.ends_at AND s.starts_at BETWEEN now()-interval '2 hours' AND now()-interval '15 minutes'
        AND EXISTS(SELECT 1 FROM shift_members m WHERE m.shift_id=s.id) AND NOT EXISTS(SELECT 1 FROM shift_attendance a WHERE a.shift_id=s.id)`)).rows;
    for (const s of late) await tell(c, await admins(c), null, { kind: 'late', title: `${s.name} is not opened`, body: `The shift started at ${clock(s.starts_at)}: ${s.team}`, target: 'shifts', once: 'closed:' + s.id });
    await c.query(`DELETE FROM notifications WHERE created_at < now()-interval '${KEEP_DAYS} days'`);
  });
}

// ---------- sending to phones ----------

let key: { client_email: string; private_key: string; project_id: string; token_uri: string } | null | undefined;
function fcmKey() {
  if (key !== undefined) return key;
  const file = process.env.FCM_KEY_FILE;
  if (!file) return key = null;
  try { key = JSON.parse(readFileSync(file, 'utf8')); } catch (e: any) { console.error('[notify] Firebase key not readable:', e?.code || 'bad file'); key = null; }
  return key ?? null;
}

let access = { token: '', until: 0 };
async function accessToken(k: NonNullable<ReturnType<typeof fcmKey>>): Promise<string> {
  if (access.until > Date.now()) return access.token;
  const now = Math.floor(Date.now() / 1000), b64 = (o: any) => Buffer.from(JSON.stringify(o)).toString('base64url');
  const head = b64({ alg: 'RS256', typ: 'JWT' }) + '.' + b64({ iss: k.client_email, scope: 'https://www.googleapis.com/auth/firebase.messaging', aud: k.token_uri, iat: now, exp: now + 3600 });
  const r = await fetch(k.token_uri, {
    method: 'POST', signal: AbortSignal.timeout(10000), headers: { 'content-type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion: head + '.' + createSign('RSA-SHA256').update(head).sign(k.private_key, 'base64url') }),
  });
  const j: any = await r.json().catch(() => ({}));
  if (!r.ok || !j.access_token) throw new Error(`Firebase login failed (${r.status})`);
  access = { token: j.access_token, until: Date.now() + (Number(j.expires_in || 3600) - 300) * 1000 };
  return access.token;
}

/** ok: delivered to Firebase. gone: the app was removed from that phone. retry: try again later. */
async function push(token: string, m: { id: number; title: string; body: string; target: string; kind: string }): Promise<'ok' | 'gone' | 'retry' | 'bad'> {
  const k = fcmKey()!;
  const r = await fetch(`${process.env.FCM_URL || 'https://fcm.googleapis.com'}/v1/projects/${k.project_id}/messages:send`, {
    method: 'POST', signal: AbortSignal.timeout(10000), headers: { authorization: `Bearer ${await accessToken(k)}`, 'content-type': 'application/json' },
    body: JSON.stringify({ message: {
      token, notification: { title: m.title, body: m.body }, data: { target: m.target, id: String(m.id) },
      android: { priority: 'HIGH', ttl: '14400s', notification: { channel_id: ['shift', 'reminder'].includes(m.kind) ? 'shifts' : 'work', tag: 'n' + m.id } },
    } }),
  });
  if (r.ok) return 'ok';
  const e: any = (await r.json().catch(() => ({})) as any)?.error;
  const code = (e?.details || []).map((d: any) => d.errorCode).find(Boolean) || e?.status || r.status;
  if (code === 'UNREGISTERED' || code === 'SENDER_ID_MISMATCH') return 'gone';
  if (r.status === 401) access.until = 0;
  console.error('[notify] Firebase refused a message:', code);
  return r.status === 401 || r.status === 429 || r.status >= 500 ? 'retry' : 'bad';
}

/** Messages of one kind for one person that wait together (a week of shifts) become one on the phone. */
export async function sendWaiting(): Promise<number> {
  if (!fcmKey()) return 0;
  const wait = Number(process.env.PUSH_DELAY_S ?? 15);
  const rows = (await pool.query(`UPDATE notifications SET pushed_at=now(), push_tries=push_tries+1 WHERE id IN (SELECT id FROM notifications
      WHERE pushed_at IS NULL AND created_at <= now()-make_interval(secs => $1) AND created_at + make_interval(mins => push_tries) <= now() ORDER BY id LIMIT 500 FOR UPDATE SKIP LOCKED)
    RETURNING id, staff_id, kind, title, body, target, push_tries, read_at IS NULL AND created_at>now()-interval '2 hours' AS fresh`, [wait])).rows;
  const groups = new Map<string, any[]>();
  for (const r of rows.filter(r => r.fresh).sort((a, b) => num(a.id) - num(b.id))) { const g = r.staff_id + r.kind; groups.set(g, [...(groups.get(g) ?? []), r]); }
  let sent = 0;
  await Promise.all([...groups.values()].map(async g => {
    const last = g[g.length - 1], same = g.every(x => x.title === last.title);
    const m = g.length === 1 ? last : { ...last, title: same ? `${last.title} (${g.length})` : `${g.length} new messages`,
      body: g.slice(0, 5).map(x => same ? x.body : `${x.title}. ${x.body}`).join('\n') + (g.length > 5 ? `\nand ${g.length - 5} more` : '') };
    const phones = (await pool.query('SELECT d.token FROM push_devices d JOIN staff w ON w.id=d.staff_id WHERE d.staff_id=$1 AND w.active', [last.staff_id])).rows;
    let again = false;
    for (const { token } of phones) {
      const r = await push(token, { ...m, id: num(m.id) }).catch(e => { console.error('[notify] not sent:', e?.message); return 'retry' as const; });
      if (r === 'ok') sent++;
      if (r === 'gone') await pool.query('DELETE FROM push_devices WHERE token=$1', [token]);
      if (r === 'retry') again = true;
    }
    if (again && last.push_tries < 5) await pool.query('UPDATE notifications SET pushed_at=NULL WHERE id = ANY($1::bigint[])', [g.map(x => x.id)]);
  }));
  return sent;
}

let started = false;
export function startNotifier() {
  if (started || process.env.BBT_TEST === '1') return;
  started = true;
  const every = (ms: number, what: string, f: () => Promise<any>) => {
    let running = false;
    setInterval(async () => { if (running) return; running = true; try { await f(); } catch (e: any) { console.error(`[notify] ${what} failed:`, e?.message); } finally { running = false; } }, ms).unref();
  };
  every(60_000, 'reminders', sendReminders);
  every(5_000, 'sending', sendWaiting);
  console.log(`[notify] Phone notifications: ${fcmKey() ? 'on' : 'off (FCM_KEY_FILE is not set)'}`);
}

// ---------- the app ----------

@Controller()
export class NotificationsApi {
  /** This phone wants notifications for the person logged in on it, until they log out (not only while the 12-hour login lasts). Its token moves along when someone else logs in. */
  @Post('me/device')
  async device(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const token = str(b?.token, 4096);
    if (/\s/.test(token)) throw new BadRequestException('Invalid token');
    await pool.query('INSERT INTO push_devices(token,session_hash,staff_id) VALUES($1,$2,$3) ON CONFLICT (token) DO UPDATE SET session_hash=EXCLUDED.session_hash, staff_id=EXCLUDED.staff_id, updated_at=now()', [token, hash(h.slice(7)), a.id]);
    return { ok: true };
  }

  @Get('me/notifications')
  async list(@Headers('authorization') h: string) {
    const a: Actor = await auth(h);
    const items = (await pool.query('SELECT id::int, kind, title, body, target, created_at AS "createdAt", read_at IS NOT NULL AS read FROM notifications WHERE staff_id=$1 ORDER BY id DESC LIMIT 100', [a.id])).rows;
    return { unread: (await pool.query('SELECT count(*)::int AS n FROM notifications WHERE staff_id=$1 AND read_at IS NULL', [a.id])).rows[0].n, items };
  }

  /** {upTo: id}: everything up to that message. {opened: id}: that message and older ones of the same kind (a tap on the phone). */
  @Post('me/notifications/read')
  async read(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const one = b?.upTo === undefined, id = one ? b?.opened : b.upTo;
    if (!Number.isSafeInteger(id) || id < 0) throw new BadRequestException('upTo or opened required');
    return { read: (await pool.query(`UPDATE notifications SET read_at=now() WHERE staff_id=$1 AND id<=$2 AND read_at IS NULL
      AND (NOT $3 OR kind=(SELECT kind FROM notifications WHERE id=$2 AND staff_id=$1))`, [a.id, id, one])).rowCount };
  }

  /** Admin: run the reminders and the sending now (the server does both by itself; used by the tests). */
  @Post('notifications/run')
  async run(@Headers('authorization') h: string) {
    admin(await auth(h));
    await sendReminders();
    return { sent: await sendWaiting() };
  }
}
