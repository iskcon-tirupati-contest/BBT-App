// Phase 1 inventory operations: receipts, challans, returns, short close, adjustments, counts, ledger.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { db, rid, get, post, ok, status, login, adminLogin, qtyAt, assertLedgerInvariant } from './helpers.mjs';

const S = {};
const lines = (...pairs) => pairs.map(([bookId, quantity]) => ({ bookId, quantity }));

test('setup', async () => {
  S.admin = await adminLogin();
  const loc = async (name, kind) => (await ok(post('/locations', { name, kind }, S.admin))).id;
  S.g = await loc('Inv Godown', 'godown');
  S.a = await loc('Inv Stall A', 'stall');
  S.b = await loc('Inv Stall B', 'stall');
  const book = async (sku, title) => (await ok(post('/books', { sku, title, language: 'English', pricePaise: 10000 }, S.admin))).id;
  S.x = await book('INV-X', 'Book X');
  S.y = await book('INV-Y', 'Book Y');
  await ok(post('/staff', { username: 'inv_gm', password: 'GodownPass1234!', role: 'godown_manager', locationIds: [S.g] }, S.admin));
  await ok(post('/staff', { username: 'inv_seller', password: 'SellerPass1234!', role: 'staff', locationIds: [S.a] }, S.admin));
  S.gm = await login('inv_gm', 'GodownPass1234!');
  S.seller = await login('inv_seller', 'SellerPass1234!');
});

test('goods receipt: multi-line, godown keeper only', async () => {
  const body = { requestId: rid(), locationId: S.g, supplier: 'BBT Mumbai', invoiceRef: 'INV-77', lines: lines([S.x, 50], [S.y, 30]) };
  assert.deepEqual(await ok(post('/receipts/batch', body, S.gm)), { id: body.requestId, lineCount: 2, units: 80 });
  await status(post('/receipts/batch', { ...body, requestId: rid() }, S.seller), 403);
  await status(post('/receipts/batch', { ...body, requestId: rid(), lines: lines([S.x, 1], [S.x, 2]) }, S.gm), 400);
  await status(post('/receipts/batch', { ...body, requestId: rid(), locationId: S.a }, S.admin), 400); // stall is not a godown
  assert.equal(await qtyAt(S.g, S.x), 50);
  assert.equal((await ok(get('/receipts', S.gm)))[0].units, 80);
});

test('dispatch challan, partial receive, receive-all auto-closes', async () => {
  const c1 = await ok(post('/transfers/batch', { requestId: rid(), sourceId: S.g, destinationId: S.a, lines: lines([S.x, 10], [S.y, 5]), notes: 'Morning load' }, S.gm));
  assert.equal(c1.kind, 'dispatch');
  assert.equal(typeof c1.challanNo, 'number');
  assert.equal(await qtyAt(S.g, S.x), 40);
  await status(post('/transfers/batch', { requestId: rid(), sourceId: S.g, destinationId: S.a, lines: lines([S.x, 1]) }, S.seller), 403);
  await status(post('/transfers/batch', { requestId: rid(), sourceId: S.g, destinationId: S.a, lines: lines([S.x, 999]) }, S.gm), 409);

  const open = await ok(get('/transfers?open=true', S.seller));
  assert.equal(open.filter(r => r.id === c1.id).length, 2);
  assert.ok(open.every(r => r.title && r.source_name));

  await ok(post('/transfers/receive', { requestId: rid(), transferId: c1.id, bookId: S.x, quantity: 4 }, S.seller));
  const all = await ok(post('/transfers/receive-all', { requestId: rid(), transferId: c1.id }, S.seller));
  assert.equal(all.received.length, 2);
  assert.equal(await qtyAt(S.a, S.x), 10);
  assert.equal(await qtyAt(S.a, S.y), 5);
  const detail = await ok(get(`/transfers/${c1.id}`, S.seller));
  assert.ok(detail.closed_at);
  assert.ok(detail.lines.every(l => l.pending === 0));
  await status(post('/transfers/receive', { requestId: rid(), transferId: c1.id, bookId: S.x, quantity: 1 }, S.seller), 409);
});

test('stall returns to godown; only godown keeper receives it', async () => {
  const dir = await ok(get('/locations/directory', S.seller));
  assert.ok(dir.some(l => l.id === S.g && l.kind === 'godown')); // seller can find the godown to return to
  const r = await ok(post('/transfers/batch', { requestId: rid(), sourceId: S.a, destinationId: S.g, lines: lines([S.x, 3]) }, S.seller));
  assert.equal(r.kind, 'return');
  assert.equal(await qtyAt(S.a, S.x), 7);
  await status(post('/transfers/receive-all', { requestId: rid(), transferId: r.id }, S.seller), 403);
  await ok(post('/transfers/receive-all', { requestId: rid(), transferId: r.id }, S.gm));
  assert.equal(await qtyAt(S.g, S.x), 43); // 40 + 3 returned
});

test('short challan: close needs notes; admin can restore shortfall to source', async () => {
  const c2 = await ok(post('/transfers/batch', { requestId: rid(), sourceId: S.g, destinationId: S.a, lines: lines([S.x, 5]) }, S.gm));
  await ok(post('/transfers/receive', { requestId: rid(), transferId: c2.id, bookId: S.x, quantity: 3 }, S.seller));
  await status(post('/transfers/close', { requestId: rid(), transferId: c2.id }, S.seller), 400);
  const closed = await ok(post('/transfers/close', { requestId: rid(), transferId: c2.id, notes: '2 copies missing in bundle' }, S.seller));
  assert.deepEqual(closed.shortLines, [{ bookId: S.x, quantity: 2 }]);
  assert.equal(closed.restoredToSource, false);
  assert.equal(await qtyAt(S.a, S.x), 10);
  assert.equal(await qtyAt(S.g, S.x), 38); // 43 - 5 dispatched (shortage is not restored)

  const c3 = await ok(post('/transfers/batch', { requestId: rid(), sourceId: S.g, destinationId: S.a, lines: lines([S.x, 4]) }, S.gm));
  await status(post('/transfers/close', { requestId: rid(), transferId: c3.id, notes: 'never loaded', restoreToSource: true }, S.seller), 403);
  await ok(post('/transfers/close', { requestId: rid(), transferId: c3.id, notes: 'never loaded', restoreToSource: true }, S.admin));
  assert.equal(await qtyAt(S.g, S.x), 38); // 38 - 4 dispatched + 4 restored
  assert.equal(await qtyAt(S.a, S.x), 10);
});

test('stall-to-stall transfer is admin only', async () => {
  await status(post('/transfers/batch', { requestId: rid(), sourceId: S.a, destinationId: S.b, lines: lines([S.y, 2]) }, S.seller), 403);
  const t = await ok(post('/transfers/batch', { requestId: rid(), sourceId: S.a, destinationId: S.b, lines: lines([S.y, 2]) }, S.admin));
  assert.equal(t.kind, 'stall_transfer');
  await ok(post('/transfers/receive-all', { requestId: rid(), transferId: t.id }, S.admin));
  assert.equal(await qtyAt(S.a, S.y), 3);
  assert.equal(await qtyAt(S.b, S.y), 2);
});

test('adjustments: admin only, reason + notes, cannot go negative', async () => {
  const body = { requestId: rid(), locationId: S.a, reason: 'damaged', notes: 'Water damage', lines: [{ bookId: S.x, delta: -2 }] };
  await status(post('/adjustments', body, S.seller), 403);
  await status(post('/adjustments', { ...body, requestId: rid(), notes: '' }, S.admin), 400);
  await status(post('/adjustments', { ...body, requestId: rid(), reason: 'whatever' }, S.admin), 400);
  await status(post('/adjustments', { ...body, requestId: rid(), lines: [{ bookId: S.x, delta: -100 }] }, S.admin), 409);
  assert.equal((await ok(post('/adjustments', body, S.admin))).netDelta, -2);
  assert.equal(await qtyAt(S.a, S.x), 8);
  assert.equal((await ok(get('/adjustments', S.admin)))[0].lines[0].delta, -2);
});

test('stock count posts counted-minus-system, preserving movements made after counting', async () => {
  await status(post('/stock-counts', { requestId: rid(), locationId: S.a }, S.seller), 403);
  const k = await ok(post('/stock-counts', { requestId: rid(), locationId: S.a, notes: 'Monthly' }, S.admin));
  await status(post('/stock-counts', { requestId: rid(), locationId: S.a }, S.admin), 409);
  await ok(post('/stock-counts/lines', { requestId: rid(), countId: k.id, lines: [{ bookId: S.x, countedQty: 7 }] }, S.admin)); // system 8
  await ok(post('/adjustments', { requestId: rid(), locationId: S.a, reason: 'found', notes: 'Found in back shelf', lines: [{ bookId: S.x, delta: 5 }] }, S.admin));
  const detail = await ok(get(`/stock-counts/${k.id}`, S.admin));
  assert.equal(detail.lines[0].difference, -1);
  const ap = await ok(post('/stock-counts/approve', { requestId: rid(), countId: k.id }, S.admin));
  assert.deepEqual([ap.adjustedLines, ap.netDelta], [1, -1]);
  assert.equal(await qtyAt(S.a, S.x), 12);
  await status(post('/stock-counts/lines', { requestId: rid(), countId: k.id, lines: [{ bookId: S.x, countedQty: 1 }] }, S.admin), 409);
});

test('ledger shows running balance ending at current stock', async () => {
  const l = await ok(get(`/ledger?locationId=${S.a}&bookId=${S.x}`, S.seller));
  assert.equal(l.currentQty, 12);
  assert.equal(l.unrecordedOpening, 0);
  assert.equal(l.movements[0].kind, 'count');
  assert.equal(l.movements[0].balance, 12);
  await status(get(`/ledger?locationId=${S.g}&bookId=${S.x}`, S.seller), 403);
  await assertLedgerInvariant();
});

test.after(() => db.end());
