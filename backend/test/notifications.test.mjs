// App notifications: who is told what, reminders, and sending through (a fake) Firebase.
import { test, before, after } from 'node:test';
import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { rid, istDay, get, post, ok, status, login, adminLogin, db } from './helpers.mjs';

const S = {};
const pushes = [];
let logins = 0, answer = null; // answer: [status, error code] for the next messages
const fcm = createServer((req, res) => {
  let raw = '';
  req.on('data', d => raw += d).on('end', () => {
    const send = (code, o) => { res.writeHead(code, { 'content-type': 'application/json' }); res.end(JSON.stringify(o)); };
    if (req.url === '/token') { logins++; assert.equal(new URLSearchParams(raw).get('assertion').split('.').length, 3); return send(200, { access_token: 'fake-access', expires_in: 3600 }); }
    assert.equal(req.url, '/v1/projects/bbt-test/messages:send');
    assert.equal(req.headers.authorization, 'Bearer fake-access');
    if (answer) return send(answer[0], { error: { status: 'X', details: [{ errorCode: answer[1] }] } });
    pushes.push(JSON.parse(raw).message);
    send(200, { name: 'x' });
  });
});
before(() => new Promise(done => fcm.listen(Number(process.env.FCM_PORT), '127.0.0.1', done)));
after(() => new Promise(done => { fcm.closeAllConnections?.(); fcm.close(done); }));

const run = async () => { pushes.length = 0; await ok(post('/notifications/run', {}, S.admin)); return [...pushes]; };
const mine = async token => (await ok(get('/me/notifications', token))).items;
const titles = async token => (await mine(token)).map(n => n.title);
const at = h => new Date(Date.now() + h * 3600e3).toISOString();
const allocate = (staffIds, from, to, day = 0) => ok(post('/shifts/allocate', { requestId: rid(), locationId: S.stall, businessDate: istDay(day), startsAt: at(from), endsAt: at(to), staffIds }, S.admin));
const person = async (username, role, locationIds) => (await ok(post('/staff', { username, password: 'NtPass123456!', role, locationIds }, S.admin))).id;

test('setup: people, places and their phones', async () => {
  S.admin = await adminLogin();
  await db.query('UPDATE notifications SET pushed_at=now()');
  S.godown = (await ok(post('/locations', { name: 'Nt Godown', kind: 'godown' }, S.admin))).id;
  S.stall = (await ok(post('/locations', { name: 'Nt Stall', kind: 'stall' }, S.admin))).id;
  S.book = (await ok(post('/books', { sku: 'NT-1', title: 'Nt book', language: 'English', pricePaise: 10000 }, S.admin))).id;
  await ok(post('/receipts/batch', { requestId: rid(), locationId: S.godown, lines: [{ bookId: S.book, quantity: 50 }] }, S.admin));
  S.raviId = await person('nt_ravi', 'seller', [S.stall]);
  S.sitaId = await person('nt_sita', 'seller', [S.stall]);
  S.keeperId = await person('nt_keeper', 'godown_manager', [S.godown]);
  for (const n of ['ravi', 'sita', 'keeper']) S[n] = await login('nt_' + n, 'NtPass123456!');
  await ok(post('/me/device', { token: 'phone-admin' }, S.admin));
  await ok(post('/me/device', { token: 'phone-ravi' }, S.ravi));
  await status(post('/me/device', { token: 'x' }, 'wrong'), 401);
  await status(post('/notifications/run', {}, S.ravi), 403);
});

test('a new shift is told to the people on it, on their phone and in the list', async () => {
  await allocate([S.raviId, S.sitaId], 30, 34, 1);
  const p = await run();
  assert.equal(p.length, 1); // Sita has no phone; the admin did it
  assert.equal(p[0].token, 'phone-ravi');
  assert.equal(p[0].notification.title, 'New shift for you');
  assert.match(p[0].notification.body, /^Nt Stall: /);
  assert.deepEqual([p[0].data.target, p[0].android.notification.channel_id], ['home', 'shifts']);
  assert.deepEqual(await titles(S.sita), ['New shift for you']);
  assert.equal((await run()).length, 0); // never twice
  assert.equal(logins, 1);
});

test('several shifts made together arrive as one; a change undone at once is not told', async () => {
  await allocate([S.raviId], 54, 58, 2);
  await allocate([S.raviId], 78, 82, 3);
  await allocate([S.raviId, S.sitaId], 78, 82, 3);
  await allocate([S.raviId], 78, 82, 3);
  const p = await run();
  assert.equal(p.length, 1);
  assert.equal(p[0].notification.title, 'New shift for you (2)');
  assert.equal(p[0].notification.body.split('\n').length, 2);
  assert.equal((await mine(S.sita)).length, 1);
  await allocate([S.sitaId], 54, 58, 2);
  assert.equal((await run())[0].notification.title, 'Shift cancelled');
});

test('reading clears the count, and what was read is not sent to the phone', async () => {
  const before = await ok(get('/me/notifications', S.sita));
  assert.equal(before.unread, 2);
  assert.equal((await ok(post('/me/notifications/read', { upTo: before.items[0].id }, S.sita))).read, 2);
  assert.equal((await ok(get('/me/notifications', S.sita))).unread, 0);
  await status(post('/me/notifications/read', { upTo: 'all' }, S.sita), 400);
  // A tap on the phone reads that message and the older ones of its kind, for its owner only.
  const last = (await mine(S.ravi))[0].id;
  assert.equal((await ok(post('/me/notifications/read', { opened: last }, S.sita))).read, 0);
  assert.equal((await ok(post('/me/notifications/read', { opened: last }, S.ravi))).read, 4);
});

test('books sent: the godown packs, the stall expects them; a ticket goes to the admin and its answer to the seller', async () => {
  await allocate([S.raviId], 0.3, 1);
  await run();
  const t = await ok(post('/transfers/batch', { requestId: rid(), sourceId: S.godown, destinationId: S.stall, lines: [{ bookId: S.book, quantity: 10 }] }, S.admin));
  assert.equal((await run())[0].data.target, 'stock');
  assert.equal((await titles(S.ravi))[0], 'Books sent to Nt Stall');
  assert.equal((await titles(S.keeper))[0], 'Pack books for Nt Stall');
  const k = await ok(post('/transfers/check', { requestId: rid(), transferId: t.id, lines: [{ bookId: S.book, missing: 2, damaged: 0 }] }, S.ravi));
  const [p] = await run();
  assert.deepEqual([p.token, p.notification.title, p.data.target], ['phone-admin', 'Ticket from Nt Stall', 'restock']);
  assert.match((await mine(S.keeper))[0].body, /2 missing/);
  await ok(post('/stock-tickets/resolve', { requestId: rid(), ticketId: k.ticketId, resolution: 'godown', note: 'Found on the shelf' }, S.admin));
  assert.equal((await run())[0].notification.body, 'Found on the shelf');
});

test('reminders: before the start, when late, at the end; each only once', async () => {
  // The shift from the last test starts in 18 minutes and its reminder went out with it.
  assert.equal((await titles(S.ravi)).filter(x => x.startsWith('Your shift starts at')).length, 1);
  const shift = (await db.query("SELECT s.id FROM shifts s WHERE s.location_id=$1 AND s.business_date=$2 AND s.status='scheduled'", [S.stall, istDay()])).rows[0].id;
  await db.query("UPDATE shifts SET starts_at=now()-interval '20 minutes' WHERE id=$1", [shift]);
  const late = (await run()).map(p => [p.token, p.notification.title]).sort();
  assert.deepEqual(late, [['phone-admin', 'Nt Stall is not opened'], ['phone-ravi', 'Your shift has started']]);
  assert.equal((await run()).length, 0);
  await db.query("INSERT INTO shift_attendance(shift_id,staff_id,checkin_photo,checkin_lat,checkin_lng) VALUES($1,$2,$3,13.6,79.4)", [shift, S.raviId, rid()]);
  await db.query("UPDATE shifts SET ends_at=now()-interval '1 minute' WHERE id=$1", [shift]);
  assert.deepEqual((await run()).map(p => p.notification.title).filter(x => x !== 'Close your shift now'), ['Your shift is over']);
});

test('a profile that is verified, and a removed app or a logout that ends the phone', async () => {
  await ok(post('/staff/verify', { requestId: rid(), staffId: S.raviId, verified: true }, S.admin));
  answer = [503, 'UNAVAILABLE'];
  assert.equal((await run()).length, 0);
  answer = null;
  await db.query("UPDATE notifications SET created_at=created_at-interval '2 minutes' WHERE pushed_at IS NULL");
  assert.equal((await run())[0].notification.title, 'Your profile is verified'); // tried again after Firebase was down
  answer = [404, 'UNREGISTERED'];
  await ok(post('/staff/verify', { requestId: rid(), staffId: S.raviId, verified: false }, S.admin));
  await run();
  answer = null;
  assert.equal((await db.query("SELECT 1 FROM push_devices WHERE token='phone-ravi'")).rowCount, 0);
  // The same phone, now used by Sita: only she is told on it, until she logs out.
  await ok(post('/me/device', { token: 'phone-ravi' }, S.ravi));
  await ok(post('/me/device', { token: 'phone-ravi' }, S.sita));
  for (const staffId of [S.raviId, S.sitaId]) await ok(post('/staff/verify', { requestId: rid(), staffId, verified: true }, S.admin));
  assert.equal((await run()).length, 1);
  await ok(post('/auth/logout', {}, S.sita));
  await ok(post('/staff/verify', { requestId: rid(), staffId: S.sitaId, verified: false }, S.admin));
  assert.equal((await run()).length, 0);
});

test('a broken notification never stops the work', async () => {
  await db.query('ALTER TABLE notifications RENAME TO notifications_away');
  try { await ok(post('/staff/verify', { requestId: rid(), staffId: S.raviId, verified: false }, S.admin)); }
  finally { await db.query('ALTER TABLE notifications_away RENAME TO notifications'); }
});
