// Phase 4: barcode lookup/linking and Razorpay dynamic-QR checkout against a fake Razorpay server.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { createHmac } from 'node:crypto';
import { API, db, rid, istDay, get, post, ok, status, login, adminLogin, qtyAt, assertLedgerInvariant } from './helpers.mjs';

const S = {};
const RZP_PORT = Number(process.env.RZP_PORT || 4299);
const fake = { n: 0, qrs: new Map(), payments: new Map(), failNext: false };

const server = http.createServer((req, res) => {
  let body = '';
  req.on('data', c => (body += c));
  req.on('end', () => {
    const send = (code, json) => { res.writeHead(code, { 'content-type': 'application/json' }); res.end(JSON.stringify(json)); };
    if (req.headers.authorization !== 'Basic ' + Buffer.from('rzp_test_fake:fake_secret').toString('base64')) return send(401, { error: { description: 'bad key' } });
    if (req.method === 'POST' && req.url === '/v1/payments/qr_codes') {
      if (fake.failNext) { fake.failNext = false; return send(500, { error: { description: 'Razorpay down' } }); }
      const b = JSON.parse(body);
      const id = `qr_test_${++fake.n}`;
      fake.qrs.set(id, { ...b, closed: false });
      return send(200, { id, image_url: `http://127.0.0.1:${RZP_PORT}/qr/${id}.png`, payment_amount: b.payment_amount, status: 'active' });
    }
    const m = req.url.match(/^\/v1\/payments\/qr_codes\/([^/]+)\/(payments|close)$/);
    if (m && m[2] === 'payments' && req.method === 'GET') return send(200, { items: fake.payments.get(m[1]) || [] });
    if (m && m[2] === 'close' && req.method === 'POST') { fake.qrs.get(m[1]).closed = true; return send(200, { id: m[1], status: 'closed' }); }
    send(404, { error: { description: 'not found' } });
  });
});

const lines = (...pairs) => pairs.map(([bookId, quantity]) => ({ bookId, quantity }));
const start = (token, l) => post('/payments/razorpay/start', { requestId: rid(), locationId: S.stall, shiftId: S.shift, lines: l }, token);
const orderStatus = (id, token = S.seller) => get(`/payments/razorpay/orders/${id}`, token);
const qrOf = async orderId => (await db.query('SELECT qr_id FROM razorpay_orders WHERE id=$1', [orderId])).rows[0].qr_id;
const pay = (qrId, id, amount) => fake.payments.set(qrId, [{ id, amount, status: 'captured' }]);

async function webhook(qrId, paymentId, amount, secret = process.env.RAZORPAY_WEBHOOK_SECRET) {
  const raw = JSON.stringify({ event: 'qr_code.credited', payload: { qr_code: { entity: { id: qrId } }, payment: { entity: { id: paymentId, amount, status: 'captured' } } } });
  const res = await fetch(API + '/webhooks/razorpay', {
    method: 'POST', body: raw,
    headers: { 'content-type': 'application/json', 'x-razorpay-signature': createHmac('sha256', secret).update(raw).digest('hex') },
  });
  return res.status;
}

test('setup: fake Razorpay, stall with stock, open shift', async () => {
  await new Promise(r => server.listen(RZP_PORT, '127.0.0.1', r));
  S.admin = await adminLogin();
  S.godown = (await ok(post('/locations', { name: 'Ck Godown', kind: 'godown' }, S.admin))).id;
  S.stall = (await ok(post('/locations', { name: 'Ck Stall', kind: 'stall' }, S.admin))).id;
  S.gita = (await ok(post('/books', { sku: 'CK-1', isbn: '0-306-40615-2', title: 'Ck Gita', language: 'Telugu', pricePaise: 25000 }, S.admin))).id;
  S.ssr = (await ok(post('/books', { sku: 'CK-2', title: 'Ck SSR', language: 'English', pricePaise: 10000 }, S.admin))).id;
  await ok(post('/receipts/batch', { requestId: rid(), locationId: S.godown, lines: lines([S.gita, 20], [S.ssr, 20]) }, S.admin));
  const c = await ok(post('/transfers/batch', { requestId: rid(), sourceId: S.godown, destinationId: S.stall, lines: lines([S.gita, 10], [S.ssr, 10]) }, S.admin));
  await ok(post('/transfers/receive-all', { requestId: rid(), transferId: c.id }, S.admin));
  const staff = async (username, role) => (await ok(post('/staff', { username, password: 'CheckoutPass123!', role, locationIds: [S.stall] }, S.admin))).id;
  S.sellerId = await staff('ck_seller', 'staff');
  S.otherId = await staff('ck_other', 'staff');
  await staff('ck_mgr', 'stall_manager');
  [S.seller, S.other, S.mgr] = await Promise.all(['ck_seller', 'ck_other', 'ck_mgr'].map(u => login(u, 'CheckoutPass123!')));
  if (!(await db.query('SELECT 1 FROM incentive_rules')).rowCount)
    await ok(post('/incentive-rules', { requestId: rid(), rateBps: 400, effectiveFrom: '2026-01-01' }, S.admin));
  const now = Date.now();
  S.shift = (await ok(post('/shifts', { requestId: rid(), locationId: S.stall, businessDate: istDay(), startsAt: new Date(now - 3600e3).toISOString(), endsAt: new Date(now + 8 * 3600e3).toISOString() }, S.admin))).id;
  await ok(post('/shifts/members', { requestId: rid(), shiftId: S.shift, staffIds: [S.sellerId, S.otherId] }, S.admin));
  await ok(post('/shifts/open', { requestId: rid(), shiftId: S.shift }, S.admin));
});

test('barcode lookup matches ISBN-10 and printed EAN-13; managers link new codes', async () => {
  assert.equal((await ok(get('/barcodes/9780306406157', S.seller))).book_id, S.gita); // EAN-13 printed on the book
  assert.equal((await ok(get('/barcodes/0306406152', S.seller))).book_id, S.gita);
  await status(get('/barcodes/123456789', S.seller), 404);
  await status(post('/barcodes', { requestId: rid(), bookId: S.ssr, code: 'BBT-0001' }, S.seller), 403);
  await ok(post('/barcodes', { requestId: rid(), bookId: S.ssr, code: 'BBT-0001' }, S.mgr));
  assert.equal((await ok(get('/barcodes/bbt0001', S.seller))).book_id, S.ssr);
  await status(post('/barcodes', { requestId: rid(), bookId: S.ssr, code: '9780306406157' }, S.mgr), 409); // already Gita's ISBN
  const row = (await ok(get('/stock', S.seller))).find(r => r.location_id === S.stall && r.book_id === S.ssr);
  assert.deepEqual(row.barcodes, ['BBT0001']);
});

test('Razorpay order: QR for exact total, nothing sold until paid, webhook settles once', async () => {
  assert.equal((await ok(get('/payments/config', S.seller))).razorpay, true);
  await status(start(S.seller, lines([S.gita, 99])), 409); // more than stock
  await status(start(S.mgr, lines([S.gita, 1])), 403); // manager is not on this shift
  const o = await ok(start(S.seller, lines([S.gita, 2], [S.ssr, 1])));
  S.o1 = o.orderId;
  assert.deepEqual([o.status, o.amountPaise], ['pending', 60000]);
  assert.match(o.qrImageUrl, /qr_test_/);
  const qr = await qrOf(S.o1);
  assert.equal(fake.qrs.get(qr).payment_amount, 60000);
  assert.equal(fake.qrs.get(qr).usage, 'single_use');
  assert.equal(await qtyAt(S.stall, S.gita), 10);
  await status(post('/shifts/close', { requestId: rid(), shiftId: S.shift, countedCashPaise: 0, declaredUpiPaise: 0 }, S.mgr), 409); // QR still live
  assert.equal((await ok(orderStatus(S.o1))).status, 'pending');
  await status(orderStatus(S.o1, S.other), 403);

  assert.equal(await webhook(qr, 'pay_ck_1', 60000, 'wrong-secret'), 401);
  assert.equal(await webhook(qr, 'pay_ck_1', 60000), 201);
  assert.equal(await webhook(qr, 'pay_ck_1', 60000), 201); // Razorpay retries are harmless
  const done = await ok(orderStatus(S.o1));
  assert.deepEqual([done.status, done.saleId, done.paymentId], ['paid', S.o1, 'pay_ck_1']);
  assert.equal(await qtyAt(S.stall, S.gita), 8);
  const p = (await db.query('SELECT method, amount_paise, razorpay_payment_id FROM sale_payments WHERE sale_id=$1', [S.o1])).rows;
  assert.deepEqual(p, [{ method: 'upi', amount_paise: '60000', razorpay_payment_id: 'pay_ck_1' }]);
});

test('payment found by polling Razorpay when the customer pays and the seller taps cancel', async () => {
  const o = await ok(start(S.seller, lines([S.ssr, 1])));
  pay(await qrOf(o.orderId), 'pay_ck_2', 10000);
  const r = await ok(post('/payments/razorpay/cancel', { orderId: o.orderId }, S.seller));
  assert.equal(r.status, 'paid');
  assert.equal(await qtyAt(S.stall, S.ssr), 8);
});

test('mixed: QR for the UPI part only; paying it records cash + UPI on one sale', async () => {
  const body = { requestId: rid(), locationId: S.stall, shiftId: S.shift, lines: lines([S.gita, 1]), cashPaise: 25000 };
  await status(post('/payments/razorpay/start', body, S.seller), 400); // cash covers everything: use cash instead
  const o = await ok(post('/payments/razorpay/start', { ...body, requestId: rid(), cashPaise: 5000 }, S.seller));
  assert.deepEqual([o.amountPaise, o.cashPaise, o.totalPaise], [20000, 5000, 25000]);
  const qr = await qrOf(o.orderId);
  assert.equal(fake.qrs.get(qr).payment_amount, 20000);
  assert.equal(await webhook(qr, 'pay_ck_mix', 20000), 201);
  assert.equal((await ok(orderStatus(o.orderId))).status, 'paid');
  const p = (await db.query('SELECT method, amount_paise FROM sale_payments WHERE sale_id=$1 ORDER BY method', [o.orderId])).rows;
  assert.deepEqual(p, [{ method: 'cash', amount_paise: '5000' }, { method: 'upi', amount_paise: '20000' }]);
  assert.equal((await db.query('SELECT payment_method FROM sales WHERE id=$1', [o.orderId])).rows[0].payment_method, 'mixed');
});

test('cancel closes the QR; Razorpay outage creates no order', async () => {
  const o = await ok(start(S.seller, lines([S.ssr, 1])));
  const qr = await qrOf(o.orderId);
  assert.equal((await ok(post('/payments/razorpay/cancel', { orderId: o.orderId }, S.seller))).status, 'cancelled');
  assert.equal(fake.qrs.get(qr).closed, true);
  const before = (await db.query('SELECT count(*)::int AS n FROM razorpay_orders')).rows[0].n;
  fake.failNext = true;
  await status(start(S.seller, lines([S.ssr, 1])), 503);
  assert.equal((await db.query('SELECT count(*)::int AS n FROM razorpay_orders')).rows[0].n, before);
});

test('wrong amount goes to admin review; expiry unblocks shift close; late payment is reviewed', async () => {
  const bad = await ok(start(S.other, lines([S.ssr, 1])));
  assert.equal(await webhook(await qrOf(bad.orderId), 'pay_ck_3', 5000), 201);
  assert.equal((await ok(orderStatus(bad.orderId, S.other))).status, 'needs_review');
  const review = await ok(get('/payments/razorpay/review', S.admin));
  assert.ok(review.some(r => r.orderId === bad.orderId && r.paidAmountPaise === 5000));
  await status(get('/payments/razorpay/review', S.seller), 403);

  const late = await ok(start(S.seller, lines([S.ssr, 1])));
  await db.query("UPDATE razorpay_orders SET expires_at=now()-interval '1 minute' WHERE id=$1", [late.orderId]);
  assert.equal((await ok(orderStatus(late.orderId))).status, 'expired');

  // 60000 + 10000 UPI from the first two orders, plus the mixed sale: 5000 cash + 20000 UPI.
  const closed = await ok(post('/shifts/close', { requestId: rid(), shiftId: S.shift, countedCashPaise: 5000, declaredUpiPaise: 90000 }, S.mgr));
  assert.deepEqual([closed.totalPaise, closed.cashDifferencePaise, closed.upiDifferencePaise], ['95000', '0', '0']);

  assert.equal(await webhook(await qrOf(late.orderId), 'pay_ck_4', 10000), 201);
  const r = await ok(orderStatus(late.orderId));
  assert.equal(r.status, 'needs_review');
  assert.match(r.reviewReason, /Open shift required/);
  assert.equal(await qtyAt(S.stall, S.ssr), 8);
  await assertLedgerInvariant();
});

test.after(async () => { server.close(); await db.end(); });
