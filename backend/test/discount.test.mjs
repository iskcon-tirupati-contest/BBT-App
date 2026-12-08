// Phase 17: whole-sale discount (role limits, reason, payments for the net total, receipt, pro-rata returns, report).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { db, rid, istDay, get, post, ok, status, login, adminLogin, qtyAt } from './helpers.mjs';

const S = {};
const lines = (...pairs) => pairs.map(([bookId, quantity]) => ({ bookId, quantity }));
const sell = (body, token = S.seller) => post('/sales', { requestId: rid(), locationId: S.stall, shiftId: S.shift, ...body }, token);

test('setup: stall, two titles, seller + manager on an open shift', async () => {
  S.admin = await adminLogin();
  S.godown = (await ok(post('/locations', { name: 'Ds Godown', kind: 'godown' }, S.admin))).id;
  S.stall = (await ok(post('/locations', { name: 'Ds Stall', kind: 'stall' }, S.admin))).id;
  S.gita = (await ok(post('/books', { sku: 'DS-1', title: 'Ds Gita', language: 'Telugu', pricePaise: 30000 }, S.admin))).id;
  S.ssr = (await ok(post('/books', { sku: 'DS-2', title: 'Ds SSR', language: 'English', pricePaise: 5000 }, S.admin))).id;
  await ok(post('/receipts/batch', { requestId: rid(), locationId: S.godown, lines: lines([S.gita, 20], [S.ssr, 20]) }, S.admin));
  const t = await ok(post('/transfers/batch', { requestId: rid(), sourceId: S.godown, destinationId: S.stall, lines: lines([S.gita, 10], [S.ssr, 10]) }, S.admin));
  await ok(post('/transfers/receive-all', { requestId: rid(), transferId: t.id }, S.admin));
  const staff = async (username, role) => (await ok(post('/staff', { username, password: 'DsPass123456!', role, locationIds: [S.stall] }, S.admin))).id;
  S.sellerId = await staff('ds_seller', 'staff');
  S.mgrId = await staff('ds_mgr', 'stall_manager');
  S.seller = await login('ds_seller', 'DsPass123456!');
  S.mgr = await login('ds_mgr', 'DsPass123456!');
  await ok(post('/payment-qr-codes', { requestId: rid(), qrIdentifier: 'DS-QR', locationId: S.stall, purpose: 'books' }, S.admin));
  S.qr = (await ok(get('/payment-qr-codes', S.seller))).find(q => q.location_id === S.stall).id;
  if (!(await db.query('SELECT 1 FROM incentive_rules')).rowCount)
    await ok(post('/incentive-rules', { requestId: rid(), rateBps: 400, effectiveFrom: '2026-01-01' }, S.admin));
  const now = Date.now();
  S.shift = (await ok(post('/shifts', { requestId: rid(), locationId: S.stall, businessDate: istDay(), startsAt: new Date(now - 3600e3).toISOString(), endsAt: new Date(now + 8 * 3600e3).toISOString() }, S.admin))).id;
  await ok(post('/shifts/members', { requestId: rid(), shiftId: S.shift, staffIds: [S.sellerId, S.mgrId] }, S.admin));
  await ok(post('/shifts/open', { requestId: rid(), shiftId: S.shift }, S.admin));
});

test('config tells each role its discount limit', async () => {
  assert.equal((await ok(get('/payments/config', S.seller))).discountMaxPct, 10);
  assert.equal((await ok(get('/payments/config', S.mgr))).discountMaxPct, 25);
});

test('discount validation: reason optional, role limits, no negatives', async () => {
  const two = lines([S.gita, 2]); // 60000
  await status(sell({ paymentMethod: 'cash', lines: two, discountPaise: -100, discountReason: 'x' }), 400);
  await status(sell({ paymentMethod: 'cash', lines: two, discountPaise: 6001, discountReason: 'Bulk' }), 403); // seller max 10% = 6000
  await status(post('/payments/razorpay/start', { requestId: rid(), locationId: S.stall, shiftId: S.shift, lines: two, discountPaise: 6001, discountReason: 'Bulk' }, S.seller), 403);
  // Reason may be omitted; a small in-limit discount is accepted.
  const s = await ok(sell({ paymentMethod: 'cash', lines: lines([S.ssr, 1]), discountPaise: 500 }));
  assert.equal(s.totalPaise, 4500);
  assert.equal(s.discountPaise, 500);
  assert.equal(await qtyAt(S.stall, S.gita), 10); // gita untouched by the refused attempts
  assert.equal(await qtyAt(S.stall, S.ssr), 9);
});

test('seller cash sale with 10% discount: payment, detail and receipt show the net total', async () => {
  const s = await ok(sell({ paymentMethod: 'cash', lines: lines([S.gita, 2]), discountPaise: 6000, discountReason: 'Bulk purchase' }));
  assert.equal(s.totalPaise, 54000);
  assert.equal(s.discountPaise, 6000);
  assert.equal(s.cashPaise, 54000);
  S.discounted = s.id;
  const d = await ok(get(`/sales/${s.id}`, S.seller));
  assert.deepEqual([d.grossPaise, d.discountPaise, d.totalPaise, d.discountReason], [60000, 6000, 54000, 'Bulk purchase']);
  assert.deepEqual(d.payments.map(p => [p.method, p.amountPaise]), [['cash', 54000]]);
  const r = await ok(get(`/sales/${s.id}/receipt`, S.seller));
  assert.match(r.text, /SUBTOTAL\s+₹600/);
  assert.match(r.text, /DISCOUNT\s+-₹60/);
  assert.match(r.text, /TOTAL\s+₹540/);
  const mine = await ok(get('/sales/mine', S.seller));
  assert.equal(mine.find(x => x.id === s.id).totalPaise, 54000);
});

test('manager may give up to 25%; mixed payment splits the discounted total', async () => {
  const two = lines([S.gita, 1], [S.ssr, 2]); // 40000
  await status(sell({ paymentMethod: 'mixed', lines: two, qrCodeId: S.qr, cashPaise: 36000, discountPaise: 4000, discountReason: 'Devotee' }, S.mgr), 400); // cash = net
  const s = await ok(sell({ paymentMethod: 'mixed', lines: two, qrCodeId: S.qr, cashPaise: 10000, discountPaise: 10000, discountReason: 'Temple guest' }, S.mgr));
  assert.deepEqual([s.totalPaise, s.cashPaise, s.upiPaise], [30000, 10000, 20000]);
  await status(sell({ paymentMethod: 'cash', lines: two, discountPaise: 10001, discountReason: 'Too much' }, S.mgr), 403);
});

test('returns on a discounted sale refund in proportion; the last one pays the exact remainder', async () => {
  const r1 = await ok(post('/returns', { requestId: rid(), saleId: S.discounted, shiftId: S.shift, lines: lines([S.gita, 1]), refundMethod: 'cash', reason: 'Duplicate copy' }, S.mgr));
  assert.equal(r1.refundPaise, 27000); // 30000 × 54000 / 60000
  const r2 = await ok(post('/returns', { requestId: rid(), saleId: S.discounted, shiftId: S.shift, lines: lines([S.gita, 1]), refundMethod: 'cash', reason: 'Changed mind' }, S.mgr));
  assert.equal(r2.refundPaise, 27000); // 54000 - 27000
  const d = await ok(get(`/sales/${S.discounted}`, S.mgr));
  assert.equal(d.returnedPaise, d.totalPaise);
});

test('sales summary reports discounts given', async () => {
  const r = await ok(get(`/reports/sales-summary?from=${istDay()}&to=${istDay()}&locationId=${S.stall}`, S.admin));
  assert.equal(r.totals.discount_paise, 16500); // 500 (no reason) + 6000 + 10000
  assert.equal(r.totals.discounted, 3);
  assert.equal(r.totals.total_paise, 4500 + 54000 + 30000); // payments are already net of discount
});
