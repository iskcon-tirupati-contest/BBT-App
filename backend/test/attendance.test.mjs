// Shift attendance: Open Shift / Close Shift windows, photo + GPS, last-one-out cash close,
// present-only incentive credit, and the 23:59 auto-close sweep.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { db, rid, istDay, get, post, ok, status, login, adminLogin } from './helpers.mjs';

const S = {};
const STALL = { latitude: 13.6288, longitude: 79.4192 };
const photo = Buffer.concat([Buffer.from([0xff, 0xd8, 0xff, 0xe0]), Buffer.alloc(200, 7)]).toString('base64');
const here = { ...STALL, accuracyM: 12, deviceTime: new Date().toISOString() };
const lines = (...pairs) => pairs.map(([bookId, quantity]) => ({ bookId, quantity }));
const checkin = (shiftId, token, extra = {}) => post('/attendance/checkin', { requestId: rid(), shiftId, photo, ...here, ...extra }, token);
const checkout = (shiftId, token, extra = {}) => post('/attendance/checkout', { requestId: rid(), shiftId, photo, ...here, ...extra }, token);
const iso = (ms) => new Date(Date.now() + ms).toISOString();
const shift = async (locationId, fromMs, toMs, staffIds, day = istDay()) => {
  const id = (await ok(post('/shifts', { requestId: rid(), locationId, businessDate: day, startsAt: iso(fromMs), endsAt: iso(toMs) }, S.admin))).id;
  await ok(post('/shifts/members', { requestId: rid(), shiftId: id, staffIds }, S.admin));
  return id;
};
/** Move a shift's times directly (the shift guard trigger locks open shifts, so lift it for the test). */
const moveShift = async (id, sql) => {
  await db.query('ALTER TABLE shifts DISABLE TRIGGER shift_status_guard');
  try { await db.query(`UPDATE shifts SET ${sql} WHERE id=$1`, [id]); } finally { await db.query('ALTER TABLE shifts ENABLE TRIGGER shift_status_guard'); }
};

test('setup: pinned stall with stock, two sellers', async () => {
  S.admin = await adminLogin();
  S.godown = (await ok(post('/locations', { name: 'At Godown', kind: 'godown' }, S.admin))).id;
  S.stall = (await ok(post('/locations', { name: 'At Stall', kind: 'stall' }, S.admin))).id;
  S.stall2 = (await ok(post('/locations', { name: 'At Stall Two', kind: 'stall' }, S.admin))).id;
  S.book = (await ok(post('/books', { sku: 'AT-1', title: 'At Gita', language: 'English', pricePaise: 25000 }, S.admin))).id;
  await ok(post('/receipts/batch', { requestId: rid(), locationId: S.godown, lines: lines([S.book, 10]) }, S.admin));
  const t = await ok(post('/transfers/batch', { requestId: rid(), sourceId: S.godown, destinationId: S.stall, lines: lines([S.book, 5]) }, S.admin));
  await ok(post('/transfers/receive-all', { requestId: rid(), transferId: t.id }, S.admin));
  const pin = await ok(post('/locations/pin', { locationId: S.stall, ...STALL, accuracyM: 5, radiusM: 100 }, S.admin));
  assert.equal(pin.geofence_m, 100);
  const staff = async (u) => (await ok(post('/staff', { username: u, password: 'AtPass123456!', role: 'staff', locationIds: [S.stall, S.stall2] }, S.admin))).id;
  S.w1 = await staff('at_w1'); S.w2 = await staff('at_w2');
  S.t1 = await login('at_w1', 'AtPass123456!'); S.t2 = await login('at_w2', 'AtPass123456!');
  if (!(await db.query('SELECT 1 FROM incentive_rules')).rowCount)
    await ok(post('/incentive-rules', { requestId: rid(), rateBps: 400, effectiveFrom: '2026-01-01' }, S.admin));
  S.a = await shift(S.stall, -3600e3, 3600e3, [S.w1, S.w2]);
  S.later = await shift(S.stall, 3 * 3600e3, 4 * 3600e3, [S.w1]);
});

test('Open Shift is refused before the start, without a real fix, or without a photo', async () => {
  assert.match((await status(checkin(S.later, S.t1), 409)).message, /unlocks at/);
  assert.match((await status(checkin(S.a, S.t1, { mocked: true }), 403)).message, /Fake GPS/);
  await status(checkin(S.a, S.t1, { photo: 'abc' }), 400);
  await status(checkin(S.a, S.t1, { latitude: undefined }), 400);
});

test('first Open Shift opens the stall shift; selling works; Close is locked until the end', async () => {
  const r = await ok(checkin(S.a, S.t1));
  assert.equal(r.shiftOpened, true);
  assert.ok(r.distanceM <= 5);
  assert.equal((await db.query('SELECT status FROM shifts WHERE id=$1', [S.a])).rows[0].status, 'open');
  await status(checkin(S.a, S.t1), 409); // already opened
  const me = await ok(get('/attendance/me', S.t1));
  assert.equal(me.shifts.find(x => x.shiftId === S.a).phase, 'on_duty');
  assert.equal(me.shifts.find(x => x.shiftId === S.later).phase, 'before');
  assert.match((await status(checkout(S.a, S.t1), 409)).message, /unlocks at/);
  await status(post('/shifts/members', { requestId: rid(), shiftId: S.a, staffIds: [S.w2] }, S.admin), 409); // w1 opened: can't be removed
  await ok(post('/sales', { requestId: rid(), locationId: S.stall, shiftId: S.a, paymentMethod: 'cash', lines: lines([S.book, 1]) }, S.t1));
  // w2 is on the shift but has not opened it: no selling on someone else's check-in.
  assert.match((await status(post('/sales', { requestId: rid(), locationId: S.stall, shiftId: S.a, paymentMethod: 'cash', lines: lines([S.book, 1]) }, S.t2), 403)).message, /Open your shift/);
});

test('after the end: late Open is absent; last one out must count cash; only present members earn', async () => {
  await moveShift(S.a, "ends_at=now()-interval '1 minute'");
  assert.match((await status(checkin(S.a, S.t2), 409)).message, /marked absent/);
  assert.equal((await ok(get('/attendance/me', S.t2))).shifts.find(x => x.shiftId === S.a).phase, 'missed');
  assert.match((await status(checkout(S.a, S.t1), 409)).message, /count the cash/);
  const r = await ok(checkout(S.a, S.t1, { countedCashPaise: 25000, declaredUpiPaise: 0 }));
  assert.equal(r.stallClosed, true);
  const inc = (await db.query('SELECT staff_id, sales_credit_paise::int AS c FROM incentive_allocations WHERE shift_id=$1', [S.a])).rows;
  assert.equal(inc.find(x => x.staff_id === S.w1).c, 12500); // 25000 ÷ 2
  assert.equal(inc.find(x => x.staff_id === S.w2).c, 0);
  const day = await ok(get(`/attendance?date=${istDay()}`, S.admin));
  const row = (id) => day.rows.find(x => x.shiftId === S.a && x.staffId === id);
  assert.equal(row(S.w1).status, 'present');
  assert.equal(row(S.w2).status, 'absent');
  // Photo: admin may view it, another seller may not.
  const res = await fetch(process.env.API_URL + `/attendance/photo/${row(S.w1).checkin.photoId}`, { headers: { authorization: `Bearer ${S.admin}` } });
  assert.equal(res.status, 200);
  assert.equal(res.headers.get('content-type'), 'image/jpeg');
  await status(get(`/attendance/photo/${row(S.w1).checkin.photoId}`, S.t2), 403);
});

test('23:59 sweep: a shift nobody closed is auto-closed and the person counts absent', async () => {
  const c = await shift(S.stall2, -3600e3, 3600e3, [S.w2]); // stall two is not pinned: any real fix is accepted
  const r = await ok(checkin(c, S.t2, { latitude: 17.4, longitude: 78.5 }));
  assert.equal(r.distanceM, null);
  await ok(post('/attendance/sweep', {}, S.admin));
  assert.equal((await db.query('SELECT status FROM shifts WHERE id=$1', [c])).rows[0].status, 'open'); // not yet 23:59
  await moveShift(c, "business_date=business_date-1, starts_at=starts_at-interval '1 day', ends_at=ends_at-interval '1 day'");
  const sw = await ok(post('/attendance/sweep', {}, S.admin));
  assert.ok(sw.shifts >= 1 && sw.attendance >= 1);
  const closing = (await db.query('SELECT auto_closed, closed_by FROM shift_closings WHERE shift_id=$1', [c])).rows[0];
  assert.deepEqual([closing.auto_closed, closing.closed_by], [true, null]);
  const day = await ok(get(`/attendance?date=${istDay(-1)}`, S.admin));
  assert.equal(day.rows.find(x => x.shiftId === c).status, 'absent_not_closed');
  await status(checkout(c, S.t2), 409);
  const h = await ok(get(`/staff/${S.w2}/history?days=7`, S.admin));
  assert.equal(h.attendance.shiftsAttended, 0); // absent on A, auto-closed on C
});

test('who closed their own shift cannot sell any more, though the stall is still open for the others', async () => {
  const d = await shift(S.stall2, -3600e3, 3600e3, [S.w1, S.w2]);
  const any = { latitude: 17.4, longitude: 78.5 };
  await ok(checkin(d, S.t1, any)); await ok(checkin(d, S.t2, any));
  await ok(post('/adjustments', { requestId: rid(), locationId: S.stall2, reason: 'found', notes: 'Test stock', lines: [{ bookId: S.book, delta: 20 }] }, S.admin));
  const sale = (token, extra = {}) => post('/sales', { requestId: rid(), locationId: S.stall2, shiftId: d, paymentMethod: 'cash', lines: lines([S.book, 1]), ...extra }, token);
  await ok(sale(S.t1));
  await moveShift(d, "ends_at=now()-interval '1 minute'");
  assert.equal((await ok(checkout(d, S.t1, any))).stallClosed, false);
  assert.match((await status(sale(S.t1), 403)).message, /closed your shift/);
  await status(sale(S.t1, { clientCreatedAt: iso(180e3) }), 403);
  await ok(sale(S.t1, { clientCreatedAt: iso(-600e3) })); // made without network before closing
  await ok(sale(S.t2)); // the other seller goes on
});
