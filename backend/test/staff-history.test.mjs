// Staff Directory profile: GET /staff/:id/history (attendance, stalls, sales, daily series; admin only).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { db, rid, istDay, get, post, ok, status, login, adminLogin } from './helpers.mjs';

const S = {};
const lines = (...pairs) => pairs.map(([bookId, quantity]) => ({ bookId, quantity }));

test('setup: stall with stock, a seller on an open shift who makes one sale, plus a future shift', async () => {
  S.admin = await adminLogin();
  S.godown = (await ok(post('/locations', { name: 'Sh Godown', kind: 'godown' }, S.admin))).id;
  S.stall = (await ok(post('/locations', { name: 'Sh Stall', kind: 'stall' }, S.admin))).id;
  S.book = (await ok(post('/books', { sku: 'SH-1', title: 'Sh Gita', language: 'English', pricePaise: 25000 }, S.admin))).id;
  await ok(post('/receipts/batch', { requestId: rid(), locationId: S.godown, lines: lines([S.book, 10]) }, S.admin));
  const t = await ok(post('/transfers/batch', { requestId: rid(), sourceId: S.godown, destinationId: S.stall, lines: lines([S.book, 5]) }, S.admin));
  await ok(post('/transfers/receive-all', { requestId: rid(), transferId: t.id }, S.admin));
  S.sellerId = (await ok(post('/staff', { username: 'sh_seller', password: 'ShPass123456!', role: 'staff', locationIds: [S.stall] }, S.admin))).id;
  S.seller = await login('sh_seller', 'ShPass123456!');
  if (!(await db.query('SELECT 1 FROM incentive_rules')).rowCount)
    await ok(post('/incentive-rules', { requestId: rid(), rateBps: 400, effectiveFrom: '2026-01-01' }, S.admin));
  const now = Date.now();
  S.shift = (await ok(post('/shifts', { requestId: rid(), locationId: S.stall, businessDate: istDay(), startsAt: new Date(now - 3600e3).toISOString(), endsAt: new Date(now + 6 * 3600e3).toISOString() }, S.admin))).id;
  await ok(post('/shifts/members', { requestId: rid(), shiftId: S.shift, staffIds: [S.sellerId] }, S.admin));
  await ok(post('/shifts/open', { requestId: rid(), shiftId: S.shift }, S.admin));
  await ok(post('/sales', { requestId: rid(), locationId: S.stall, shiftId: S.shift, paymentMethod: 'cash', lines: lines([S.book, 2]), discountPaise: 1000 }, S.seller));
  const d = istDay(2);
  await ok(post('/shifts/allocate', { requestId: rid(), locationId: S.stall, staffIds: [S.sellerId], businessDate: d, startsAt: `${d}T08:00:00+05:30`, endsAt: `${d}T14:00:00+05:30` }, S.admin));
});

test('history reports attendance, stalls, sales and a daily series', async () => {
  const h = await ok(get(`/staff/${S.sellerId}/history?days=14`, S.admin));
  assert.equal(h.staff.username, 'sh_seller');
  assert.equal(h.attendance.shiftsAttended, 1);
  assert.equal(h.attendance.daysWorked, 1);
  assert.equal(h.attendance.upcomingShifts, 1);
  assert.equal(h.attendance.attendancePct, 100);
  assert.deepEqual(h.stalls.map(s => [s.name, s.shifts]), [['Sh Stall', 1]]);
  assert.deepEqual([h.sales.count, h.sales.netPaise, h.sales.books], [1, 49000, 2]);
  assert.equal(h.daily.length, 14);
  const today = h.daily[h.daily.length - 1];
  assert.deepEqual([today.day, today.salesPaise, today.shifts], [istDay(), 49000, 1]);
  assert.equal(h.recentShifts[0].attended, false); // the future shift sorts first and is not attended yet
  assert.equal(h.upcoming.length, 1);
});

test('history is admin/auditor only and 404s for unknown staff', async () => {
  await status(get(`/staff/${S.sellerId}/history`, S.seller), 403);
  await status(get('/staff/00000000-0000-4000-8000-000000000000/history', S.admin), 404);
});

test('the auditor can open the dashboard and stalls overview, a seller cannot', async () => {
  const admin = await adminLogin();
  for (const [username, role] of [['ov_auditor', 'auditor'], ['ov_seller', 'seller']]) await ok(post('/staff', { username, password: 'OvPass123456!', role, locationIds: [] }, admin));
  assert.ok(Array.isArray((await ok(get('/admin/overview', await login('ov_auditor', 'OvPass123456!')))).stalls));
  await status(get('/admin/overview', await login('ov_seller', 'OvPass123456!')), 403);
});
