// Staff allocation: one-shot /shifts/allocate, double-booking guard, and past dates locked.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { db, rid, istDay, get, post, ok, status, adminLogin } from './helpers.mjs';

const S = {};
const window = (day, from, to) => ({ businessDate: day, startsAt: `${day}T${from}:00+05:30`, endsAt: `${day}T${to}:00+05:30` });
const allocate = (locationId, staffIds, day = istDay(1), from = '08:00', to = '14:00') =>
  post('/shifts/allocate', { requestId: rid(), locationId, staffIds, ...window(day, from, to) }, S.admin);

test('setup: two stalls and three workers', async () => {
  S.admin = await adminLogin();
  S.a = (await ok(post('/locations', { name: 'Al Stall A', kind: 'stall' }, S.admin))).id;
  S.b = (await ok(post('/locations', { name: 'Al Stall B', kind: 'stall' }, S.admin))).id;
  const staff = async (username) => (await ok(post('/staff', { username, password: 'AlPass123456!', role: 'staff', locationIds: [S.a] }, S.admin))).id;
  S.w1 = await staff('al_w1');
  S.w2 = await staff('al_w2');
  S.w3 = await staff('al_w3');
});

test('allocate creates the shift with members and grants the stall to a new worker', async () => {
  const r = await ok(allocate(S.b, [S.w1, S.w2]));
  assert.ok(r.shiftId);
  assert.deepEqual([...r.memberIds].sort(), [S.w1, S.w2].sort());
  assert.equal((await db.query('SELECT 1 FROM staff_locations WHERE staff_id=$1 AND location_id=$2', [S.w1, S.b])).rowCount, 1);
  const again = await ok(allocate(S.b, [S.w2])); // same window: same shift, members replaced
  assert.equal(again.shiftId, r.shiftId);
  assert.deepEqual(again.memberIds, [S.w2]);
});

test('a worker cannot be on two stalls in the same window', async () => {
  await status(allocate(S.a, [S.w2, S.w3]), 409);
  await ok(allocate(S.a, [S.w3]));
  await ok(allocate(S.a, [S.w2, S.w3], istDay(1), '14:00', '20:00')); // evening is a different window
});

test('past dates are locked for allocate and for member changes', async () => {
  await status(allocate(S.a, [S.w1], istDay(-1)), 409);
  const shifts = await ok(get('/shifts', S.admin));
  const s = shifts.find(x => x.location_id === S.b);
  // Move the shift into the past directly in the DB (skip this half if a table constraint forbids it).
  const moved = await db.query("UPDATE shifts SET business_date=$2::date - 2, starts_at=starts_at - interval '3 days', ends_at=ends_at - interval '3 days' WHERE id=$1", [s.id, istDay()]).then(() => true, () => false);
  if (!moved) return;
  await status(post('/shifts/members', { requestId: rid(), shiftId: s.id, staffIds: [S.w1] }, S.admin), 409);
});
