// Phase 3: sale voids (open shift only, excluded from every total) and management reports.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { db, rid, istDay, get, post, ok, status, login, adminLogin, qtyAt, assertLedgerInvariant } from './helpers.mjs';

const S = {};
const sale = (token, paymentMethod, quantity, extra = {}) =>
  ok(post('/sales', { requestId: rid(), locationId: S.stall, shiftId: S.shift, paymentMethod, lines: [{ bookId: S.book, quantity }], ...extra }, token));

test('setup: stall with stock, three staff, open shift', async () => {
  S.admin = await adminLogin();
  S.godown = (await ok(post('/locations', { name: 'Void Godown', kind: 'godown' }, S.admin))).id;
  S.stall = (await ok(post('/locations', { name: 'Void Stall', kind: 'stall' }, S.admin))).id;
  S.book = (await ok(post('/books', { sku: 'VOID-1', title: 'Void Book', language: 'English', pricePaise: 10000 }, S.admin))).id;
  await ok(post('/receipts/batch', { requestId: rid(), locationId: S.godown, lines: [{ bookId: S.book, quantity: 50 }] }, S.admin));
  const c = await ok(post('/transfers/batch', { requestId: rid(), sourceId: S.godown, destinationId: S.stall, lines: [{ bookId: S.book, quantity: 10 }] }, S.admin));
  await ok(post('/transfers/receive-all', { requestId: rid(), transferId: c.id }, S.admin));

  const staff = async (username, role) => (await ok(post('/staff', { username, password: 'VoidPass12345!', role, locationIds: [S.stall] }, S.admin))).id;
  S.sellerId = await staff('void_seller', 'staff');
  S.otherId = await staff('void_other', 'staff');
  await staff('void_mgr', 'stall_manager');
  S.seller = await login('void_seller', 'VoidPass12345!');
  S.other = await login('void_other', 'VoidPass12345!');
  S.mgr = await login('void_mgr', 'VoidPass12345!');

  await ok(post('/payment-qr-codes', { requestId: rid(), qrIdentifier: 'VOID-QR', locationId: S.stall, purpose: 'books' }, S.admin));
  S.qr = (await ok(get('/payment-qr-codes', S.seller))).find(q => q.location_id === S.stall).id;
  if (!(await db.query('SELECT 1 FROM incentive_rules')).rowCount)
    await ok(post('/incentive-rules', { requestId: rid(), rateBps: 400, effectiveFrom: '2026-01-01' }, S.admin));
  const now = Date.now();
  S.shift = (await ok(post('/shifts', { requestId: rid(), locationId: S.stall, businessDate: istDay(), startsAt: new Date(now - 3600e3).toISOString(), endsAt: new Date(now + 8 * 3600e3).toISOString() }, S.admin))).id;
  await ok(post('/shifts/members', { requestId: rid(), shiftId: S.shift, staffIds: [S.sellerId, S.otherId] }, S.admin));
  await ok(post('/shifts/open', { requestId: rid(), shiftId: S.shift }, S.admin));
});

test('void restores stock, is idempotent, and only seller/manager/admin may void', async () => {
  S.saleA = (await sale(S.seller, 'cash', 2)).id;
  S.saleB = (await sale(S.seller, 'upi', 1, { qrCodeId: S.qr })).id;
  assert.equal(await qtyAt(S.stall, S.book), 7);

  await status(post('/sales/void', { requestId: rid(), saleId: S.saleA, reason: 'not mine' }, S.other), 403);
  await status(post('/sales/void', { requestId: rid(), saleId: S.saleA }, S.seller), 400); // reason required
  const body = { requestId: rid(), saleId: S.saleA, reason: 'Wrong book picked' };
  const v = await ok(post('/sales/void', body, S.seller));
  assert.deepEqual([v.refundPaise, v.method, v.restoredUnits], [20000, 'cash', 2]);
  assert.deepEqual(await ok(post('/sales/void', body, S.seller)), v); // replay
  await status(post('/sales/void', { ...body, requestId: rid() }, S.seller), 409); // already voided
  assert.equal(await qtyAt(S.stall, S.book), 9);

  await ok(post('/sales/void', { requestId: rid(), saleId: S.saleB, reason: 'Customer cancelled UPI' }, S.mgr));
  S.saleC = (await sale(S.other, 'cash', 1)).id;
  assert.equal(await qtyAt(S.stall, S.book), 9);

  const mine = await ok(get('/sales/mine', S.seller));
  assert.ok(mine.filter(s => s.location_id === S.stall).every(s => s.voidedAt && s.voidReason));
  assert.equal((await ok(get(`/sales/${S.saleA}`, S.seller))).voidReason, 'Wrong book picked');
});

test('voided sales are excluded from dashboard and shift close; no voids after close', async () => {
  const d = await ok(get(`/seller/dashboard?locationId=${S.stall}`, S.seller));
  assert.deepEqual([d.personalSalesTodayPaise, d.todayStallSalesPaise, d.todayBooksDistributed, d.todayStallTxnCount], [0, 10000, 1, 1]);
  const closed = await ok(post('/shifts/close', { requestId: rid(), shiftId: S.shift, countedCashPaise: 10000, declaredUpiPaise: 0 }, S.mgr));
  assert.deepEqual([closed.totalPaise, closed.cashDifferencePaise, closed.upiDifferencePaise], ['10000', '0', '0']);
  await status(post('/sales/void', { requestId: rid(), saleId: S.saleC, reason: 'too late' }, S.admin), 409);
});

test('sales summary report', async () => {
  const q = `/reports/sales-summary?from=${istDay()}&to=${istDay()}&locationId=${S.stall}`;
  await status(get(q, S.seller), 403);
  await status(get(`/reports/sales-summary?from=2026-01-01&to=2026-12-31`, S.admin), 400); // range too long
  const r = await ok(get(q, S.admin));
  assert.deepEqual(r.totals, { txns: 1, voided: 2, books: 1, cash_paise: 10000, upi_paise: 0, offline_paise: 0, total_paise: 10000, refund_paise: 0, books_returned: 0, net_paise: 10000, discount_paise: 0, discounted: 0, donation_paise: 0, offer_value_paise: 0 });
  assert.equal(r.byDay.length, 1);
  assert.deepEqual([r.byTitle[0].book_id, r.byTitle[0].books, r.byTitle[0].total_paise], [S.book, 1, 10000]);
});

test('stock value report', async () => {
  const r = await ok(get('/reports/stock-value', S.admin));
  const stall = r.locations.find(l => l.id === S.stall);
  assert.deepEqual([stall.units, stall.value_paise, stall.unpriced_units, stall.titles], [9, 90000, 0, 1]);
  assert.equal(r.locations.find(l => l.id === S.godown).units, 40);
  await status(get('/reports/stock-value', S.seller), 403);
});

test('low stock report lists sold titles at or below threshold with godown availability', async () => {
  const r = await ok(get(`/reports/low-stock?locationId=${S.stall}&threshold=9`, S.mgr));
  assert.equal(r.rows.length, 1);
  assert.deepEqual([r.rows[0].sold_30d, r.rows[0].stall_qty, r.rows[0].godown_qty], [1, 9, 40]);
  assert.equal((await ok(get(`/reports/low-stock?locationId=${S.stall}&threshold=8`, S.mgr))).rows.length, 0);
  await status(get('/reports/low-stock', S.seller), 400); // stall staff must name their stall
  await status(get('/reports/low-stock?threshold=-1', S.admin), 400);
});

test('cash differences report', async () => {
  const q = `/reports/cash-differences?from=${istDay()}&to=${istDay()}&locationId=${S.stall}`;
  const all = await ok(get(q, S.admin));
  assert.equal(all.rows.length, 1);
  assert.deepEqual([all.rows[0].expected_cash_paise, all.rows[0].cash_diff_paise, all.rows[0].closed_by], [10000, 0, 'void_mgr']);
  assert.equal((await ok(get(q + '&onlyMismatch=true', S.admin))).rows.length, 0);
  await assertLedgerInvariant();
});

test.after(() => db.end());
