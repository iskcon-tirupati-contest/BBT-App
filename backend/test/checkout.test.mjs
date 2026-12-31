// Phase 4: barcode lookup/linking and Razorpay dynamic-QR checkout against a fake Razorpay server.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { createHmac } from 'node:crypto';
import { API, db, rid, istDay, get, post, ok, status, login, adminLogin, qtyAt, assertLedgerInvariant } from './helpers.mjs';

const S = {};
const RZP_PORT = Number(process.env.RZP_PORT || 4299);
const fake = { n: 0, qrs: new Map(), links: new Map(), payments: new Map(), linkPayments: new Map(), failNext: false };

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
      return send(200, {
        id,
        image_url: `http://127.0.0.1:${RZP_PORT}/qr/${id}.png`,
        image_content: `upi://pay?pa=bbt@rzp&pn=BBT&am=${(b.payment_amount / 100).toFixed(2)}&cu=INR&tr=${id}`,
        payment_amount: b.payment_amount,
        status: 'active',
      });
    }
    if (req.method === 'POST' && req.url === '/v1/payment_links') {
      const b = JSON.parse(body);
      const id = `plink_test_${++fake.n}`;
      fake.links.set(id, { ...b, status: 'created', cancelled: false });
      return send(200, { id, short_url: `http://127.0.0.1:${RZP_PORT}/pay/${id}`, amount: b.amount, status: 'created' });
    }
    const linkGet = req.url.match(/^\/v1\/payment_links\/([^/]+)$/);
    if (linkGet && req.method === 'GET') {
      const id = linkGet[1], link = fake.links.get(id);
      if (!link) return send(404, { error: { description: 'not found' } });
      const payments = fake.linkPayments.get(id) || [];
      return send(200, { id, status: payments.length ? 'paid' : (link.cancelled ? 'cancelled' : 'created'), payments, short_url: `http://127.0.0.1:${RZP_PORT}/pay/${id}` });
    }
    const linkCancel = req.url.match(/^\/v1\/payment_links\/([^/]+)\/cancel$/);
    if (linkCancel && req.method === 'POST') {
      const id = linkCancel[1], link = fake.links.get(id);
      if (!link) return send(404, { error: { description: 'not found' } });
      link.cancelled = true; link.status = 'cancelled';
      return send(200, { id, status: 'cancelled' });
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
  await status(post('/barcodes', { requestId: rid(), bookId: S.ssr, code: 'BBT-0001', move: true }, S.seller), 403);
  await ok(post('/barcodes', { requestId: rid(), bookId: S.ssr, code: 'BBT-0001' }, S.mgr));
  assert.equal((await ok(get('/barcodes/bbt0001', S.seller))).book_id, S.ssr);
  await status(post('/barcodes', { requestId: rid(), bookId: S.ssr, code: '9780306406157' }, S.mgr), 409); // already Gita's ISBN
  const row = (await ok(get('/stock', S.seller))).find(r => r.location_id === S.stall && r.book_id === S.ssr);
  assert.deepEqual(row.barcodes, ['BBT0001']);
});

test('a seller links an unknown barcode while selling, only to an unlinked title of the open stall', async () => {
  const link = (code, bookId, token = S.seller, more = {}) => post('/barcodes', { requestId: rid(), bookId, code, ...more }, token);
  const drop = (code, token) => post('/barcodes/unlink', { requestId: rid(), code }, token);
  await status(link('BBT-0002', S.ssr), 409); // already has a barcode
  await status(link('BBT-0002', S.gita), 409); // has an ISBN
  const away = (await ok(post('/books', { sku: 'CK-3', title: 'Ck Not Here', language: 'English', pricePaise: 10000 }, S.admin))).id;
  await status(link('BBT-0002', away), 403);
  await ok(drop('BBT-0001', S.admin));
  await ok(link('BBT-0002', S.ssr));
  const seen = (await ok(get('/barcodes/recent', S.admin)))[0];
  assert.deepEqual([seen.code, seen.book_id, seen.by_role], ['BBT0002', S.ssr, 'seller']);
  await status(get('/barcodes/recent', S.seller), 403);
  await status(drop('BBT-0002', S.other), 403); // not theirs
  await ok(drop('BBT-0002', S.seller)); // own wrong tap
  await ok(link('BBT-0002', S.ssr));
  await db.query("UPDATE book_barcodes SET created_at=now()-interval '31 minutes' WHERE code='BBT0002'");
  await status(drop('BBT-0002', S.seller), 403); // too late
  // A code that sits on the wrong title is moved by the admin in one step.
  await status(link('BBT-0002', away, S.mgr, { move: true }), 403);
  await status(link('BBT-0002', away, S.admin), 409);
  await ok(link('BBT-0002', away, S.admin, { move: true }));
  assert.equal((await ok(get('/barcodes/BBT0002', S.seller))).book_id, away);
  await status(link('9780306406157', away, S.admin, { move: true }), 409); // the catalogue ISBN itself
  await ok(link('BBT-0001', S.ssr, S.admin));
});

test('Razorpay order: QR for exact total, nothing sold until paid, webhook settles once', async () => {
  assert.equal((await ok(get('/payments/config', S.seller))).razorpay, true);
  await status(start(S.seller, lines([S.gita, 99])), 409); // more than stock
  await status(start(S.mgr, lines([S.gita, 1])), 403); // manager is not on this shift
  const o = await ok(start(S.seller, lines([S.gita, 2], [S.ssr, 1])));
  S.o1 = o.orderId;
  assert.deepEqual([o.status, o.amountPaise], ['pending', 60000]);
  assert.match(o.qrImageUrl, /qr_test_/);
  assert.match(o.qrPayload, /^upi:\/\//);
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

test('EMI payment link: under-min rejected; paid webhook settles as emi; cancel closes the link', async () => {
  const cfg = await ok(get('/payments/config', S.seller));
  assert.equal(cfg.emi, true);
  assert.equal(cfg.emiMinPaise, 10000);
  // Discounted SSR (₹99.99) is under the test EMI floor of ₹100.
  await status(post('/payments/razorpay/emi/start', {
    requestId: rid(), locationId: S.stall, shiftId: S.shift, lines: lines([S.ssr, 1]), discountPaise: 1, discountReason: 'Test',
  }, S.seller), 400);

  const o = await ok(post('/payments/razorpay/emi/start', { requestId: rid(), locationId: S.stall, shiftId: S.shift, lines: lines([S.ssr, 1]) }, S.seller));
  assert.deepEqual([o.status, o.channel, o.amountPaise], ['pending', 'emi_link', 10000]);
  assert.match(o.paymentLinkUrl, /plink_test_/);
  const linkId = (await db.query('SELECT payment_link_id FROM razorpay_orders WHERE id=$1', [o.orderId])).rows[0].payment_link_id;
  assert.ok(fake.links.has(linkId));

  const raw = JSON.stringify({
    event: 'payment_link.paid',
    payload: {
      payment_link: { entity: { id: linkId } },
      payment: { entity: { id: 'pay_emi_1', amount: 10000, status: 'captured' } },
    },
  });
  const wh = await fetch(API + '/webhooks/razorpay', {
    method: 'POST', body: raw,
    headers: { 'content-type': 'application/json', 'x-razorpay-signature': createHmac('sha256', process.env.RAZORPAY_WEBHOOK_SECRET).update(raw).digest('hex') },
  });
  assert.equal(wh.status, 201);
  const done = await ok(orderStatus(o.orderId));
  assert.deepEqual([done.status, done.saleId, done.paymentId], ['paid', o.orderId, 'pay_emi_1']);
  assert.equal((await db.query('SELECT payment_method FROM sales WHERE id=$1', [o.orderId])).rows[0].payment_method, 'emi');
  assert.deepEqual(
    (await db.query('SELECT method, amount_paise, razorpay_payment_id FROM sale_payments WHERE sale_id=$1', [o.orderId])).rows,
    [{ method: 'emi', amount_paise: '10000', razorpay_payment_id: 'pay_emi_1' }],
  );
  assert.equal(await qtyAt(S.stall, S.ssr), 7);

  const cancel = await ok(post('/payments/razorpay/emi/start', { requestId: rid(), locationId: S.stall, shiftId: S.shift, lines: lines([S.ssr, 1]) }, S.seller));
  const cancelLink = (await db.query('SELECT payment_link_id FROM razorpay_orders WHERE id=$1', [cancel.orderId])).rows[0].payment_link_id;
  assert.equal((await ok(post('/payments/razorpay/cancel', { orderId: cancel.orderId }, S.seller))).status, 'cancelled');
  assert.equal(fake.links.get(cancelLink).cancelled, true);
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

  // Prior UPI/EMI: 60000 + 10000 + 20000 + EMI 10000 = 100000; mixed cash 5000.
  const closed = await ok(post('/shifts/close', { requestId: rid(), shiftId: S.shift, countedCashPaise: 5000, declaredUpiPaise: 100000 }, S.mgr));
  assert.deepEqual([closed.totalPaise, closed.cashDifferencePaise, closed.upiDifferencePaise], ['105000', '0', '0']);

  assert.equal(await webhook(await qrOf(late.orderId), 'pay_ck_4', 10000), 201);
  const r = await ok(orderStatus(late.orderId));
  assert.equal(r.status, 'needs_review');
  assert.match(r.reviewReason, /Open shift required/);
  assert.equal(await qtyAt(S.stall, S.ssr), 7); // three SSR sales (UPI×2 + EMI); late payment did not sell
  await assertLedgerInvariant();
});


test('stall QR picture: one per stall, admin only; an Offline sale is counted apart from Online', async () => {
  const jpg = n => Buffer.concat([Buffer.from([0xff, 0xd8, 0xff, 0xe0]), Buffer.alloc(200, n)]).toString('base64');
  const put = (photo, token = S.admin, id = rid()) => post('/locations/qr', { requestId: id, locationId: S.stall, photo }, token);
  const mine = async () => (await ok(get('/payment-qr-codes', S.seller))).filter(q => q.location_id === S.stall && q.image_id);
  await status(put(jpg(1), S.seller), 403);
  await status(put(Buffer.alloc(200, 1).toString('base64')), 400);
  const once = rid(), first = await ok(put(jpg(1), S.admin, once));
  assert.deepEqual(await ok(put(jpg(1), S.admin, once)), first); // sent twice, saved once
  const second = await ok(put(jpg(2)));
  assert.equal(second.qrCodeId, first.qrCodeId);
  const qrs = await mine();
  assert.deepEqual(qrs.map(q => q.image_id), [second.imageId]);
  const img = await fetch(API + '/locations/qr/' + second.imageId, { headers: { authorization: 'Bearer ' + S.seller } });
  assert.deepEqual([img.status, img.headers.get('content-type'), Buffer.from(await img.arrayBuffer()).toString('base64')], [200, 'image/jpeg', jpg(2)]);
  assert.equal((await fetch(API + '/locations/qr/' + second.imageId)).status, 401);

  const now = Date.now(); // the test before this one closed the shift
  S.shift = (await ok(post('/shifts', { requestId: rid(), locationId: S.stall, businessDate: istDay(), startsAt: new Date(now + 9 * 3600e3).toISOString(), endsAt: new Date(now + 12 * 3600e3).toISOString() }, S.admin))).id;
  await ok(post('/shifts/members', { requestId: rid(), shiftId: S.shift, staffIds: [S.sellerId] }, S.admin));
  await ok(post('/shifts/open', { requestId: rid(), shiftId: S.shift }, S.admin));
  const sum = async () => (await ok(get(`/reports/sales-summary?from=${istDay()}&to=${istDay()}&locationId=${S.stall}`, S.admin))).totals;
  const expected = () => ok(get('/attendance/expected/' + S.shift, S.seller));
  const [b, e, stock] = [await sum(), await expected(), await qtyAt(S.stall, S.ssr)];
  const sale = extra => post('/sales', { requestId: rid(), locationId: S.stall, shiftId: S.shift, qrCodeId: first.qrCodeId, lines: lines([S.ssr, 1]), ...extra }, S.seller);
  const s1 = await ok(sale({ paymentMethod: 'upi' }));
  await ok(sale({ paymentMethod: 'mixed', cashPaise: 4000 }));
  const [b2, e2] = [await sum(), await expected()];
  assert.deepEqual([b2.upi_paise - b.upi_paise, b2.offline_paise - b.offline_paise, b2.cash_paise - b.cash_paise], [16000, 16000, 4000]);
  assert.equal(e2.expectedOfflinePaise - e.expectedOfflinePaise, 16000);
  assert.equal(await qtyAt(S.stall, S.ssr), stock - 2);
  assert.equal((await ok(get('/sales/mine', S.seller))).find(x => x.id === s1.id).offlineQr, true);
  assert.ok((await ok(get(`/reports/stall-days?from=${istDay()}&to=${istDay()}&locationId=${S.stall}`, S.admin))).totals.offlinePaise >= 16000);

  await ok(put(null));
  assert.deepEqual(await mine(), []);
  await ok(sale({ paymentMethod: 'upi' })); // a sale made without network before the picture was taken off still syncs
});

test.after(async () => { server.close(); await db.end(); });
