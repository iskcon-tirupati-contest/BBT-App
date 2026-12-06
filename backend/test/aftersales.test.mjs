// Phases 10-14: mixed (stall QR) sales, receipts, part returns, offline timestamps, paging, health.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { db, rid, istDay, get, post, ok, status, login, adminLogin, qtyAt, assertLedgerInvariant } from './helpers.mjs';

const S = {};
const lines = (...pairs) => pairs.map(([bookId, quantity]) => ({ bookId, quantity }));
const sell = (body, token = S.seller) => post('/sales', { requestId: rid(), locationId: S.stall, shiftId: S.shift, ...body }, token);
const ret = (body, token = S.mgr) => post('/returns', { requestId: rid(), shiftId: S.shift, ...body }, token);

test('setup: stall with two titles, seller + manager on an open shift', async () => {
  S.admin = await adminLogin();
  S.godown = (await ok(post('/locations', { name: 'As Godown', kind: 'godown' }, S.admin))).id;
  S.stall = (await ok(post('/locations', { name: 'As Stall', kind: 'stall' }, S.admin))).id;
  S.other = (await ok(post('/locations', { name: 'As Other Stall', kind: 'stall' }, S.admin))).id;
  S.gita = (await ok(post('/books', { sku: 'AS-1', title: 'As Gita', language: 'Telugu', pricePaise: 30000 }, S.admin))).id;
  S.ssr = (await ok(post('/books', { sku: 'AS-2', title: 'As SSR', language: 'English', pricePaise: 5000 }, S.admin))).id;
  await ok(post('/receipts/batch', { requestId: rid(), locationId: S.godown, lines: lines([S.gita, 20], [S.ssr, 20]) }, S.admin));
  const t = await ok(post('/transfers/batch', { requestId: rid(), sourceId: S.godown, destinationId: S.stall, lines: lines([S.gita, 10], [S.ssr, 10]) }, S.admin));
  await ok(post('/transfers/receive-all', { requestId: rid(), transferId: t.id }, S.admin));
  const staff = async (username, role) => (await ok(post('/staff', { username, password: 'AsPass123456!', role, locationIds: [S.stall] }, S.admin))).id;
  S.sellerId = await staff('as_seller', 'staff');
  S.mgrId = await staff('as_mgr', 'stall_manager');
  S.seller = await login('as_seller', 'AsPass123456!');
  S.mgr = await login('as_mgr', 'AsPass123456!');
  await ok(post('/payment-qr-codes', { requestId: rid(), qrIdentifier: 'AS-QR', locationId: S.stall, purpose: 'books' }, S.admin));
  S.qr = (await ok(get('/payment-qr-codes', S.seller))).find(q => q.location_id === S.stall).id;
  if (!(await db.query('SELECT 1 FROM incentive_rules')).rowCount)
    await ok(post('/incentive-rules', { requestId: rid(), rateBps: 400, effectiveFrom: '2026-01-01' }, S.admin));
  const now = Date.now();
  S.shift = (await ok(post('/shifts', { requestId: rid(), locationId: S.stall, businessDate: istDay(), startsAt: new Date(now - 3600e3).toISOString(), endsAt: new Date(now + 8 * 3600e3).toISOString() }, S.admin))).id;
  await ok(post('/shifts/members', { requestId: rid(), shiftId: S.shift, staffIds: [S.sellerId, S.mgrId] }, S.admin));
  await ok(post('/shifts/open', { requestId: rid(), shiftId: S.shift }, S.admin));
});

test('mixed sale with stall QR: cash part + UPI part, validated', async () => {
  const two = lines([S.gita, 1], [S.ssr, 2]); // 30000 + 10000 = 40000
  await status(sell({ paymentMethod: 'mixed', lines: two, qrCodeId: S.qr }), 400); // cashPaise missing
  await status(sell({ paymentMethod: 'mixed', lines: two, qrCodeId: S.qr, cashPaise: 40000 }), 400); // cash = total
  await status(sell({ paymentMethod: 'mixed', lines: two, cashPaise: 1000 }), 400); // no QR
  await status(sell({ paymentMethod: 'cash', lines: two, cashPaise: 1000 }), 400); // cashPaise only for mixed
  const s = await ok(sell({ paymentMethod: 'mixed', lines: two, qrCodeId: S.qr, cashPaise: 15000 }));
  assert.deepEqual([s.totalPaise, s.cashPaise, s.upiPaise], [40000, 15000, 25000]);
  assert.ok(s.receiptNo > 0);
  S.mixed = s.id;
  const d = await ok(get(`/sales/${s.id}`, S.seller));
  assert.equal(d.paymentMethod, 'mixed');
  assert.deepEqual(d.payments.map(p => [p.method, p.amountPaise]), [['cash', 15000], ['upi', 25000]]);
  assert.equal(await qtyAt(S.stall, S.gita), 9);
});

test('receipt numbers increase; receipt text and lookup by number', async () => {
  const a = await ok(sell({ paymentMethod: 'cash', lines: lines([S.ssr, 1]) }));
  assert.ok(a.receiptNo > (await ok(get(`/sales/${S.mixed}`, S.seller))).receiptNo);
  S.cashSale = a.id;
  const r = await ok(get(`/sales/${S.mixed}/receipt`, S.seller));
  assert.match(r.receiptLabel, /^BBT-\d{6}$/);
  assert.match(r.text, /As Stall/);
  assert.match(r.text, /TOTAL\s+₹400/);
  assert.match(r.text, /Paid by CASH\s+₹150/);
  const found = await ok(get(`/sales/by-receipt/${r.receiptLabel}`, S.mgr));
  assert.equal(found.id, S.mixed);
  assert.equal((await ok(get(`/sales/by-receipt/${r.receiptNo}`, S.mgr))).id, S.mixed);
  await status(get('/sales/by-receipt/999999999', S.mgr), 404);
});

test('offline sale keeps the phone time; bad times are refused', async () => {
  const at = new Date(Date.now() - 20 * 60000).toISOString();
  const s = await ok(sell({ paymentMethod: 'cash', lines: lines([S.ssr, 1]), clientCreatedAt: at }));
  const d = await ok(get(`/sales/${s.id}`, S.seller));
  assert.equal(new Date(d.clientCreatedAt).toISOString(), at);
  await status(sell({ paymentMethod: 'cash', lines: lines([S.ssr, 1]), clientCreatedAt: new Date(Date.now() + 2 * 3600e3).toISOString() }), 400);
  await status(sell({ paymentMethod: 'cash', lines: lines([S.ssr, 1]), clientCreatedAt: '2020-01-01T00:00:00Z' }), 400);
});

test('part return: manager only, partial quantities, stock back, cannot over-return', async () => {
  const body = { saleId: S.mixed, lines: lines([S.ssr, 1]), refundMethod: 'cash', reason: 'Duplicate copy' };
  await status(ret(body, S.seller), 403);
  await status(ret({ ...body, reason: '' }), 400);
  await status(ret({ ...body, lines: lines([S.ssr, 3]) }), 409); // only 2 sold
  const r = await ok(ret(body));
  assert.deepEqual([r.refundPaise, r.refundMethod, r.units], [5000, 'cash', 1]);
  assert.equal(await qtyAt(S.stall, S.ssr), 7); // 10 - 2 - 1 - 1 + 1
  await status(ret({ ...body, lines: lines([S.ssr, 2]) }), 409); // 1 left
  const d = await ok(get(`/sales/${S.mixed}`, S.mgr));
  assert.equal(d.returnedPaise, 5000);
  assert.equal(d.lines.find(l => l.bookId === S.ssr).returnedQty, 1);
  assert.match((await ok(get(`/sales/${S.mixed}/receipt`, S.seller))).text, /NET PAID\s+₹350/);
  await status(post('/sales/void', { requestId: rid(), saleId: S.mixed, reason: 'x' }, S.mgr), 409); // has returns
  await assertLedgerInvariant();
});

test('refund cannot exceed what the shift took by that method', async () => {
  // Shift so far: cash 15000 + 5000 + 5000 - 5000 refunded = 20000; UPI 25000. A 30000 Gita refund fits neither.
  const gita = { saleId: S.mixed, lines: lines([S.gita, 1]), reason: 'Damaged' };
  await status(ret({ ...gita, refundMethod: 'upi' }), 409);
  await status(ret({ ...gita, refundMethod: 'cash' }), 409);
  await ok(sell({ paymentMethod: 'cash', lines: lines([S.gita, 1]) })); // +30000 cash in the drawer
  const r = await ok(ret({ ...gita, refundMethod: 'cash' }));
  assert.equal(r.refundPaise, 30000);
  assert.equal(await qtyAt(S.stall, S.gita), 9); // 10 - 1 (mixed) - 1 (cash) + 1 (returned)
});

test('returns reduce the shift money at close; listed for managers and admin', async () => {
  // Cash: 15000 + 5000 + 5000 + 30000 = 55000 taken, 35000 refunded → 20000 expected. UPI: 25000.
  const expectedCash = 20000;
  const list = await ok(get(`/returns?from=${istDay()}&to=${istDay()}&locationId=${S.stall}`, S.mgr));
  assert.equal(list.filter(r => r.saleId === S.mixed).length, 2);
  await status(get(`/returns?from=${istDay()}&to=${istDay()}`, S.mgr), 403); // manager must name a stall
  assert.ok((await ok(get(`/returns?from=${istDay()}&to=${istDay()}`, S.admin))).length >= 2);
  const summary = await ok(get(`/reports/sales-summary?from=${istDay()}&to=${istDay()}&locationId=${S.stall}`, S.admin));
  assert.equal(summary.totals.refund_paise, 35000);
  assert.equal(summary.totals.net_paise, summary.totals.total_paise - 35000);

  const closed = await ok(post('/shifts/close', { requestId: rid(), shiftId: S.shift, countedCashPaise: expectedCash, declaredUpiPaise: 25000 }, S.mgr));
  assert.deepEqual([closed.cashDifferencePaise, closed.upiDifferencePaise], ['0', '0']);
  assert.equal(closed.totalPaise, String(expectedCash + 25000));
  await status(ret({ saleId: S.cashSale, lines: lines([S.ssr, 1]), refundMethod: 'cash', reason: 'late' }), 409); // shift closed
});

test('paging and health', async () => {
  const p1 = await ok(get('/sales/mine?limit=1', S.seller));
  const p2 = await ok(get('/sales/mine?limit=1&offset=1', S.seller));
  assert.equal(p1.length, 1);
  assert.equal(p2.length, 1);
  assert.notEqual(p1[0].id, p2[0].id);
  await status(get('/sales/mine?limit=0', S.seller), 400);
  await status(get('/sales/mine?limit=501', S.seller), 400);
  const h = await ok(get('/health'));
  assert.equal(h.status, 'ok');
  assert.equal(h.razorpay, 'test'); // test keys allowed outside production
});

test.after(() => db.end());
