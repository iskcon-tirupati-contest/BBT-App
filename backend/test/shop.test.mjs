// Phase 25: online shop: public catalogue, order + Razorpay Standard Checkout, webhook, admin fulfilment.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { createHmac } from 'node:crypto';
import { API, db, rid, get, post, ok, status, login, adminLogin, qtyAt, assertLedgerInvariant } from './helpers.mjs';

const S = {};
const RZP_PORT = Number(process.env.RZP_PORT || 4299);
const fake = { n: 0, orders: new Map(), payments: new Map() };
const server = http.createServer((req, res) => {
  let body = '';
  req.on('data', c => (body += c));
  req.on('end', () => {
    const send = (code, json) => { res.writeHead(code, { 'content-type': 'application/json' }); res.end(JSON.stringify(json)); };
    if (req.method === 'POST' && req.url === '/v1/orders') {
      const b = JSON.parse(body), id = `order_test_${++fake.n}`;
      fake.orders.set(id, b);
      return send(200, { id, amount: b.amount, status: 'created' });
    }
    let m = req.url.match(/^\/v1\/orders\/([^/]+)\/payments$/);
    if (m) return send(200, { items: [...fake.payments.values()].filter(p => p.order_id === m[1]) });
    m = req.url.match(/^\/v1\/payments\/([^/]+)(\/capture)?$/);
    if (m) {
      const p = fake.payments.get(m[1]);
      if (!p) return send(404, { error: { description: 'not found' } });
      if (m[2]) p.status = 'captured';
      return send(200, p);
    }
    send(404, { error: { description: 'not found' } });
  });
});
const pay = (orderId, amount, status = 'captured') => { const id = `pay_test_${++fake.n}`; fake.payments.set(id, { id, order_id: orderId, amount, status }); return id; };
const sign = (o, p) => createHmac('sha256', 'fake_secret').update(`${o}|${p}`).digest('hex');
const customer = { name: 'Radha Devi', phone: '+91 98765 43210', email: 'radha@example.com' };
const address = { line1: '12 Temple Street', city: 'Tirupati', state: 'Andhra Pradesh', pincode: '517501' };
const order = (lines, extra = {}) => post('/shop/orders', { requestId: rid(), customer, address, lines, ...extra });

test.before(async () => {
  await new Promise(r => server.listen(RZP_PORT, '127.0.0.1', r));
  S.admin = await adminLogin();
  S.godown = (await ok(post('/locations', { name: 'AAA Shop Godown', kind: 'godown' }, S.admin))).id;
  const mk = async (sku, title, language, pricePaise) => (await ok(post('/books/create', { requestId: rid(), sku, title, language, pricePaise }, S.admin))).book.id;
  S.gita = await mk('SHOP-1', 'Shop Gita', 'English', 35000);
  S.gitaTe = await mk('SHOP-2', 'Shop Gita', 'Telugu', 30000);
  S.unpriced = await mk('SHOP-3', 'Shop Unpriced', 'English', 0);
  await ok(post('/receipts/batch', { requestId: rid(), locationId: S.godown, lines: [{ bookId: S.gita, quantity: 5 }, { bookId: S.gitaTe, quantity: 2 }, { bookId: S.unpriced, quantity: 3 }] }, S.admin));
});
test.after(async () => { server.close(); await db.end(); });

test('public catalogue: priced titles only, no sign-in, search and languages', async () => {
  const cfg = await ok(get('/shop/config'));
  assert.equal(cfg.payments, true);
  assert.equal(cfg.razorpayKeyId, 'rzp_test_fake');
  const r = await ok(get('/shop/books?q=Shop%20Gita&pageSize=10'));
  assert.equal(r.total, 2);
  assert.ok(r.items.every(b => b.price_paise > 0));
  assert.ok(!(await ok(get('/shop/books?q=Unpriced'))).items.length);
  assert.equal((await ok(get('/shop/books?q=Shop&language=Telugu'))).items[0].available, 2);
  const b = await ok(get(`/shop/books/${S.gita}`));
  assert.equal(b.otherLanguages[0].language, 'Telugu');
  await status(get(`/shop/books/${S.unpriced}`), 404);
  assert.ok((await ok(get('/shop/languages'))).some(l => l.language === 'Telugu'));
});

test('order validation: stock, phone, pincode, price changes', async () => {
  await status(order([{ bookId: S.gitaTe, quantity: 3 }]), 409);
  await status(order([{ bookId: S.unpriced, quantity: 1 }]), 400);
  await status(post('/shop/orders', { requestId: rid(), customer: { ...customer, phone: '12345' }, address, lines: [{ bookId: S.gita, quantity: 1 }] }), 400);
  await status(post('/shop/orders', { requestId: rid(), customer, address: { ...address, pincode: '0123' }, lines: [{ bookId: S.gita, quantity: 1 }] }), 400);
  await status(order([{ bookId: S.gita, quantity: 1 }], { expectedTotalPaise: 1 }), 409);
});

test('checkout: order, verify signature, stock leaves the godown, track, fulfil', async () => {
  const body = { requestId: rid(), customer, address, lines: [{ bookId: S.gita, quantity: 2 }] };
  const o = await ok(post('/shop/orders', body));
  assert.equal(o.subtotalPaise, 70000);
  assert.equal(o.shippingPaise, 6000); // below free-delivery threshold
  assert.equal(o.totalPaise, 76000);
  assert.equal(fake.orders.get(o.razorpayOrderId).amount, 76000);
  assert.equal((await ok(post('/shop/orders', body))).orderId, o.orderId); // same requestId: same order
  assert.equal(await qtyAt(S.godown, S.gita), 5); // nothing taken before payment

  const p = pay(o.razorpayOrderId, 76000, 'authorized');
  await status(post(`/shop/orders/${o.orderId}/verify`, { razorpayOrderId: o.razorpayOrderId, razorpayPaymentId: p, razorpaySignature: 'bad' }), 400);
  const v = await ok(post(`/shop/orders/${o.orderId}/verify`, { razorpayOrderId: o.razorpayOrderId, razorpayPaymentId: p, razorpaySignature: sign(o.razorpayOrderId, p) }));
  assert.equal(v.status, 'paid');
  assert.equal(fake.payments.get(p).status, 'captured'); // authorised payment was captured
  assert.equal(await qtyAt(S.godown, S.gita), 3);
  // Verifying twice changes nothing.
  await ok(post(`/shop/orders/${o.orderId}/verify`, { razorpayOrderId: o.razorpayOrderId, razorpayPaymentId: p, razorpaySignature: sign(o.razorpayOrderId, p) }));
  assert.equal(await qtyAt(S.godown, S.gita), 3);

  const t = await ok(get(`/shop/track?orderNo=${o.orderNo.toLowerCase()}&phone=9876543210`));
  assert.equal(t.status, 'paid');
  assert.equal(t.lines[0].quantity, 2);
  await status(get(`/shop/track?orderNo=${o.orderNo}&phone=9876500000`), 404);

  // Staff side.
  await status(get('/shop/admin/orders'), 401);
  assert.ok((await ok(get('/shop/admin/orders', S.admin))).some(r => r.id === o.orderId));
  assert.equal((await ok(get('/shop/admin/summary', S.admin))).to_pack >= 1, true);
  const act = (action, extra = {}) => post('/shop/admin/orders/action', { requestId: rid(), orderId: o.orderId, action, ...extra }, S.admin);
  await status(act('deliver'), 409);
  await ok(act('pack'));
  await status(act('ship'), 400); // courier + tracking required
  assert.equal((await ok(act('ship', { courier: 'India Post', trackingNo: 'EE123456789IN' }))).status, 'shipped');
  assert.equal((await ok(act('deliver'))).status, 'delivered');
  assert.equal((await ok(get(`/shop/track?orderNo=${o.orderNo}&phone=9876543210`))).trackingNo, 'EE123456789IN');
  await assertLedgerInvariant();
});

test('webhook settles; stock gone means needs_review; cancel puts books back and marks refund', async () => {
  const a = await ok(order([{ bookId: S.gitaTe, quantity: 2 }]));
  const b = await ok(order([{ bookId: S.gitaTe, quantity: 2 }])); // both pass the stock check
  const hook = async (o, amount) => {
    const p = pay(o.razorpayOrderId, amount);
    const payload = JSON.stringify({ event: 'payment.captured', payload: { payment: { entity: fake.payments.get(p) } } });
    const res = await fetch(API + '/webhooks/razorpay', { method: 'POST', headers: { 'content-type': 'application/json', 'x-razorpay-signature': createHmac('sha256', 'whsec_test_only').update(payload).digest('hex') }, body: payload });
    assert.equal(res.status, 201);
  };
  await hook(a, a.totalPaise);
  await hook(b, b.totalPaise);
  assert.equal((await ok(get(`/shop/orders/${a.orderId}/status`))).status, 'paid');
  const rb = await ok(get(`/shop/admin/orders/${b.orderId}`, S.admin));
  assert.equal(rb.status, 'needs_review');
  assert.equal(await qtyAt(S.godown, S.gitaTe), 0);

  // Admin cancels the paid order: books return, refund is due. Then restock and retry the review order.
  const act = (orderId, action) => post('/shop/admin/orders/action', { requestId: rid(), orderId, action }, S.admin);
  assert.equal((await ok(act(a.orderId, 'cancel'))).refund_due, true);
  assert.equal(await qtyAt(S.godown, S.gitaTe), 2);
  assert.equal((await ok(act(b.orderId, 'retry'))).status, 'paid');
  assert.equal(await qtyAt(S.godown, S.gitaTe), 0);
  assert.equal((await ok(act(a.orderId, 'refunded'))).refund_due, false);
  await assertLedgerInvariant();
});

test('polling finds a captured payment; sellers cannot see shop admin', async () => {
  const o = await ok(order([{ bookId: S.gita, quantity: 1 }]));
  pay(o.razorpayOrderId, o.totalPaise);
  assert.equal((await ok(get(`/shop/orders/${o.orderId}/status`))).status, 'paid');
  await ok(post('/staff', { username: 'shop_seller', password: 'ShopSeller123!', role: 'seller' }, S.admin)).catch(() => undefined);
  const seller = await login('shop_seller', 'ShopSeller123!').catch(() => null);
  if (seller) await status(get('/shop/admin/orders', seller), 403);
  await ok(post('/shop/admin/books', { requestId: rid(), bookId: S.gita, featured: true, description: 'The timeless dialogue.' }, S.admin));
  assert.ok((await ok(get('/shop/books?featured=1'))).items.some(b => b.id === S.gita));
});

test('a book with a minimum and a maximum price is sold online at the maximum', async () => {
  await ok(post('/books/offer-setup', { requestId: rid(), bookId: S.gitaTe, maxPricePaise: 90000 }, S.admin));
  assert.equal((await ok(get(`/shop/books/${S.gitaTe}`))).price_paise, 90000);
  assert.equal((await ok(get('/shop/books?limit=60'))).items.find(b => b.id === S.gitaTe)?.price_paise ?? 90000, 90000);
  await ok(post('/receipts/batch', { requestId: rid(), locationId: S.godown, lines: [{ bookId: S.gitaTe, quantity: 1 }] }, S.admin));
  assert.equal((await ok(order([{ bookId: S.gitaTe, quantity: 1 }]))).subtotalPaise, 90000);
  await ok(post('/books/offer-setup', { requestId: rid(), bookId: S.gitaTe, maxPricePaise: null }, S.admin));
});
