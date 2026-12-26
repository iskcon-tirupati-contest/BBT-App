// Phase 30: closing a stall starts its restock; admin packs; the seller approves or raises a ticket; admin resolves.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { rid, istDay, get, post, ok, status, login, adminLogin, qtyAt } from './helpers.mjs';

const S = {};
const lines = (...pairs) => pairs.map(([bookId, quantity]) => ({ bookId, quantity }));
const issues = (...rows) => rows.map(([bookId, missing = 0, damaged = 0]) => ({ bookId, missing, damaged }));
const now = Date.now();
const sell = (...pairs) => ok(post('/sales', { requestId: rid(), locationId: S.stall, shiftId: S.shift, paymentMethod: 'cash', lines: lines(...pairs) }, S.seller));
const mine = async () => (await ok(get('/restocks', S.admin))).pending.find(r => r.locationId === S.stall);
const sold = r => Object.fromEntries(r.lines.map(l => [l.bookId, l.sold]));

async function openShift(fromH, toH) {
  const at = h => new Date(now + h * 3600e3).toISOString();
  S.shift = (await ok(post('/shifts', { requestId: rid(), locationId: S.stall, businessDate: istDay(), startsAt: at(fromH), endsAt: at(toH) }, S.admin))).id;
  await ok(post('/shifts/members', { requestId: rid(), shiftId: S.shift, staffIds: [S.sellerId] }, S.admin));
  await ok(post('/shifts/open', { requestId: rid(), shiftId: S.shift }, S.admin));
}
const closeShift = () => ok(post('/shifts/close', { requestId: rid(), shiftId: S.shift, countedCashPaise: 0, declaredUpiPaise: 0 }, S.admin));

test('setup', async () => {
  S.admin = await adminLogin();
  S.godown = (await ok(post('/locations', { name: 'Rs Godown', kind: 'godown' }, S.admin))).id;
  S.stall = (await ok(post('/locations', { name: 'Rs Stall', kind: 'stall' }, S.admin))).id;
  for (const k of ['a', 'b', 'x']) S[k] = (await ok(post('/books', { sku: `RS-${k}`, title: `Rs ${k}`, language: 'English', pricePaise: 10000 }, S.admin))).id;
  const all = lines([S.a, 50], [S.b, 50], [S.x, 50]);
  await ok(post('/receipts/batch', { requestId: rid(), locationId: S.godown, lines: all }, S.admin));
  const t = await ok(post('/transfers/batch', { requestId: rid(), sourceId: S.godown, destinationId: S.stall, lines: lines([S.a, 20], [S.b, 20]) }, S.admin));
  await ok(post('/transfers/receive-all', { requestId: rid(), transferId: t.id }, S.admin));
  S.sellerId = (await ok(post('/staff', { username: 'rs_seller', password: 'RsPass123456!', role: 'staff', locationIds: [S.stall] }, S.admin))).id;
  S.seller = await login('rs_seller', 'RsPass123456!');
});

test('closing the shift starts the restock with what was sold; a voided sale does not count', async () => {
  await openShift(-3, 1);
  await sell([S.a, 3], [S.b, 1]);
  const v = await sell([S.b, 5]);
  await ok(post('/sales/void', { requestId: rid(), saleId: v.id, reason: 'Wrong book' }, S.seller));
  assert.equal(await mine(), undefined);
  await closeShift();
  S.first = await mine();
  assert.deepEqual(sold(S.first), { [S.a]: 3, [S.b]: 1 });
  await status(get('/restocks', S.seller), 403);
});

test('a second shift adds to the same list, and an old list can no longer be packed', async () => {
  await openShift(1.5, 3);
  await sell([S.a, 2]);
  await closeShift();
  const r = await mine();
  assert.equal(r.id, S.first.id);
  assert.deepEqual(sold(r), { [S.a]: 5, [S.b]: 1 });
  await status(post('/restocks/pack', { requestId: rid(), restockId: r.id, revision: S.first.revision, sourceId: S.godown, lines: lines([S.a, 3]) }, S.admin), 409);
});

test('admin edits the list (quantity, removed book, new book) and packs it', async () => {
  const r = await mine();
  const body = { requestId: rid(), restockId: r.id, revision: r.revision, sourceId: S.godown, lines: lines([S.a, 6], [S.x, 4]) };
  await status(post('/restocks/pack', body, S.seller), 403);
  const p = await ok(post('/restocks/pack', body, S.admin));
  S.challan = p.id;
  assert.equal(p.units, 10);
  assert.equal(await qtyAt(S.godown, S.a), 24);
  assert.equal(await mine(), undefined);
  await status(post('/restocks/pack', { ...body, requestId: rid() }, S.admin), 409);
});

test('the seller raises a ticket: good books go into stock, the rest wait for the admin', async () => {
  const before = await qtyAt(S.stall, S.a);
  const check = (ls, note) => post('/transfers/check', { requestId: rid(), transferId: S.challan, lines: ls, note }, S.seller);
  await status(check(issues([S.a, 1])), 409); // every book must be checked
  await status(check(issues([S.a, 7], [S.x])), 400);
  const c = await ok(check(issues([S.a, 2, 1], [S.x]), 'One cover torn'));
  assert.deepEqual([c.received, c.missing, c.damaged], [7, 2, 1]);
  S.ticket = c.ticketId;
  assert.equal(await qtyAt(S.stall, S.a), before + 3);
  assert.equal(await qtyAt(S.stall, S.x), 4);
  const row = (await ok(get('/transfers', S.seller))).find(t => t.id === S.challan && t.book_id === S.a);
  assert.deepEqual([row.missing, row.damaged, row.ticket_status, row.ticket_note], [2, 1, 'open', 'One cover torn']);
  await status(check(issues([S.a], [S.x])), 409);
});

test('admin finds the missing books in the godown and resolves the ticket once', async () => {
  const before = await qtyAt(S.godown, S.a);
  const body = { requestId: rid(), ticketId: S.ticket, resolution: 'godown', note: 'Left on the packing table' };
  await status(post('/stock-tickets/resolve', body, S.seller), 403);
  await ok(post('/stock-tickets/resolve', body, S.admin));
  assert.equal(await qtyAt(S.godown, S.a), before + 2);
  await status(post('/stock-tickets/resolve', { ...body, requestId: rid() }, S.admin), 409);
  const k = (await ok(get('/restocks', S.admin))).tickets.find(t => t.id === S.ticket);
  assert.deepEqual([k.status, k.resolution, k.lines.length], ['resolved', 'godown', 1]);
});

test('the next restock counts only new sales; approving without issues opens no ticket; skip works', async () => {
  await openShift(3.5, 4.5);
  await sell([S.b, 2]);
  await closeShift();
  const r = await mine();
  assert.deepEqual(sold(r), { [S.b]: 2 });
  const p = await ok(post('/restocks/pack', { requestId: rid(), restockId: r.id, revision: r.revision, sourceId: S.godown, lines: lines([S.b, 2]) }, S.admin));
  const c = await ok(post('/transfers/check', { requestId: rid(), transferId: p.id, lines: issues([S.b]) }, S.seller));
  assert.deepEqual([c.received, c.ticketId], [2, null]);
  await openShift(5, 6);
  await sell([S.a, 1]);
  await closeShift();
  const n = await mine();
  await ok(post('/restocks/skip', { requestId: rid(), restockId: n.id, revision: n.revision }, S.admin));
  assert.equal(await mine(), undefined);
});
