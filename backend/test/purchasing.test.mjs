// Purchasing: supplier → order → super-admin approval → goods received with the bill (mismatches) → payments
// (typed, cancelled, RazorpayX webhook, payout matching). Also who may do what.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createHmac } from 'node:crypto';
import { API, rid, get, post, ok, status, login, adminLogin, qtyAt, assertLedgerInvariant, istDay } from './helpers.mjs';

const S = {};

async function payoutHook(event, entity) {
  const raw = JSON.stringify({ event, payload: { payout: { entity } } });
  const res = await fetch(API + '/webhooks/razorpayx', {
    method: 'POST', body: raw,
    headers: { 'content-type': 'application/json', 'x-razorpay-signature': createHmac('sha256', process.env.RAZORPAY_WEBHOOK_SECRET).update(raw).digest('hex') },
  });
  return { status: res.status, json: await res.json() };
}

test('setup: BBT admin, godown, books', async () => {
  S.admin = await adminLogin();
  S.godown = (await ok(post('/locations', { name: 'Purchase Godown', kind: 'godown' }, S.admin))).id;
  S.stall = (await ok(post('/locations', { name: 'Purchase Stall', kind: 'stall' }, S.admin))).id;
  await ok(post('/staff', { username: 'p_ba', password: 'BuyerPass12345!', role: 'bbt_admin', locationIds: [] }, S.admin));
  await ok(post('/staff', { username: 'p_seller', password: 'SellerPass1234!', role: 'staff', locationIds: [S.stall] }, S.admin));
  S.ba = await login('p_ba', 'BuyerPass12345!');
  S.seller = await login('p_seller', 'SellerPass1234!');
  S.b1 = (await ok(post('/books/create', { requestId: rid(), sku: 'PUR-001', title: 'Purchase Gita', language: 'Telugu', pricePaise: 25000 }, S.admin))).book.id;
  S.b2 = (await ok(post('/books/create', { requestId: rid(), sku: 'PUR-002', title: 'Purchase Bhagavatam', language: 'English', pricePaise: 50000 }, S.admin))).book.id;
  S.b3 = (await ok(post('/books/create', { requestId: rid(), sku: 'PUR-003', title: 'Purchase Extra', language: 'Hindi', pricePaise: 10000 }, S.admin))).book.id;
});

test('suppliers: add with bank details, unique name, book list; sellers are kept out', async () => {
  const body = { requestId: rid(), name: 'Sri Press', phone: '9000000001', address: 'Chennai', bankAccountName: 'Sri Press', bankAccountNumber: '50100123456789', bankIfsc: 'HDFC0001234', bankName: 'HDFC' };
  S.sup = (await ok(post('/suppliers/save', body, S.ba))).supplierId;
  await status(post('/suppliers/save', { ...body, requestId: rid(), name: 'sri press' }, S.ba), 409);
  await status(post('/suppliers/save', { requestId: rid(), name: 'Bad IFSC', bankIfsc: 'HDFC1234' }, S.ba), 400);
  await status(post('/suppliers/save', { requestId: rid(), name: 'Nope' }, S.seller), 403);
  await status(get('/suppliers', S.seller), 403);
  await ok(post('/suppliers/books', { requestId: rid(), supplierId: S.sup, lines: [{ bookId: S.b1, costPaise: 15000 }, { bookId: S.b2, costPaise: 30000 }] }, S.ba));
  const d = await ok(get(`/suppliers/${S.sup}`, S.ba));
  assert.equal(d.supplier.bank_ifsc, 'HDFC0001234');
  assert.deepEqual(d.books.map(b => [b.sku, b.cost_paise]).sort(), [['PUR-001', 15000], ['PUR-002', 30000]]);
});

test('order: draft → waiting → only the super admin approves; rejected orders can be fixed and sent again', async () => {
  const lines = [{ bookId: S.b1, quantity: 10, unitCostPaise: 15000 }, { bookId: S.b2, quantity: 5, unitCostPaise: 30000 }];
  const r = await ok(post('/purchase-orders/save', { requestId: rid(), supplierId: S.sup, locationId: S.godown, expectedDate: istDay(7), lines }, S.ba));
  S.po = r.poId;
  assert.match(r.poLabel, /^PO-\d{4,}$/);
  await status(post('/purchase-orders/save', { requestId: rid(), supplierId: S.sup, locationId: S.stall, lines }, S.ba), 400); // stalls are not delivery points
  await status(post('/purchase-orders/receive', { requestId: rid(), poId: S.po, billNo: 'X', billDate: istDay(), lines: [{ bookId: S.b1, billedQty: 1, receivedQty: 1 }] }, S.ba), 409);

  await ok(post('/purchase-orders/submit', { requestId: rid(), poId: S.po }, S.ba));
  assert.equal((await ok(get('/purchasing/summary', S.admin))).pending_approval, 1);
  await status(post('/purchase-orders/decide', { requestId: rid(), poId: S.po, approve: true }, S.ba), 403);
  await status(post('/purchase-orders/decide', { requestId: rid(), poId: S.po, approve: false }, S.admin), 400); // reason needed
  await ok(post('/purchase-orders/decide', { requestId: rid(), poId: S.po, approve: false, note: 'Too many copies of the Gita' }, S.admin));

  await ok(post('/purchase-orders/save', { requestId: rid(), id: S.po, supplierId: S.sup, locationId: S.godown, lines: [{ ...lines[0], quantity: 8 }, lines[1]] }, S.ba));
  await ok(post('/purchase-orders/submit', { requestId: rid(), poId: S.po }, S.ba));
  await ok(post('/purchase-orders/decide', { requestId: rid(), poId: S.po, approve: true, note: 'OK' }, S.admin));
  const d = await ok(get(`/purchase-orders/${S.po}`, S.ba));
  assert.equal(d.order.status, 'approved');
  assert.equal(d.order.total_paise, 8 * 15000 + 5 * 30000);
  assert.equal(d.supplier.bank_account_number, '50100123456789');
  await status(post('/purchase-orders/save', { requestId: rid(), id: S.po, supplierId: S.sup, locationId: S.godown, lines }, S.ba), 409); // approved = locked
});

test('receive with the bill: short, damaged and an extra title; only good copies enter stock', async () => {
  const before = await qtyAt(S.godown, S.b1);
  const r = await ok(post('/purchase-orders/receive', {
    requestId: rid(), poId: S.po, billNo: 'SP/101', billDate: istDay(),
    lines: [
      { bookId: S.b1, billedQty: 8, receivedQty: 6, damagedQty: 1, note: '1 torn, 1 missing' },
      { bookId: S.b2, billedQty: 3, receivedQty: 3 },
      { bookId: S.b3, billedQty: 2, receivedQty: 2, unitCostPaise: 5000 },
    ],
  }, S.ba));
  assert.equal(r.status, 'receiving');
  assert.equal(r.amountPaise, 8 * 15000 + 3 * 30000 + 2 * 5000);
  assert.equal(r.unitsAdded, 11);
  assert.equal(r.mismatches, 1);
  assert.equal(await qtyAt(S.godown, S.b1), before + 6);
  await assertLedgerInvariant();
  // The same bill number from the same supplier cannot be entered twice.
  await status(post('/purchase-orders/receive', { requestId: rid(), poId: S.po, billNo: 'sp/101', billDate: istDay(), lines: [{ bookId: S.b2, billedQty: 2, receivedQty: 2 }] }, S.ba), 409);

  const r2 = await ok(post('/purchase-orders/receive', { requestId: rid(), poId: S.po, billNo: 'SP/102', billDate: istDay(), amountPaise: 60000, lines: [{ bookId: S.b1, billedQty: 2, receivedQty: 2 }, { bookId: S.b2, billedQty: 2, receivedQty: 2 }] }, S.ba));
  assert.equal(r2.status, 'received');
  assert.equal(r2.amountPaise, 60000);
  const d = await ok(get(`/purchase-orders/${S.po}`, S.ba));
  assert.equal(d.bills.length, 2);
  assert.deepEqual(d.lines.map(l => [l.sku, l.quantity, l.received_qty, l.damaged_qty]), [['PUR-002', 5, 5, 0], ['PUR-001', 8, 8, 1], ['PUR-003', 0, 2, 0]]);
  S.bill = d.bills[0].id;
});

test('payments: typed with UTR, against a bill, no overpaying by accident, cancel keeps it visible', async () => {
  const billed = 8 * 15000 + 3 * 30000 + 2 * 5000 + 60000;
  let s = (await ok(get(`/suppliers/${S.sup}`, S.ba))).supplier;
  assert.equal(s.billed_paise, billed);
  assert.equal(s.due_paise, billed);
  await status(post('/supplier-payments', { requestId: rid(), supplierId: S.sup, amountPaise: 10000, paidOn: istDay(), method: 'bank_transfer' }, S.ba), 400); // UTR needed
  await ok(post('/supplier-payments', { requestId: rid(), supplierId: S.sup, billId: S.bill, amountPaise: 100000, paidOn: istDay(), method: 'bank_transfer', reference: 'HDFC000111' }, S.ba));
  await status(post('/supplier-payments', { requestId: rid(), supplierId: S.sup, billId: S.bill, amountPaise: 200000, paidOn: istDay(), method: 'upi', reference: 'UPI1' }, S.ba), 409);
  await status(post('/supplier-payments', { requestId: rid(), supplierId: S.sup, amountPaise: billed, paidOn: istDay(), method: 'cash' }, S.ba), 409); // more than due
  const wrong = await ok(post('/supplier-payments', { requestId: rid(), supplierId: S.sup, amountPaise: 5000, paidOn: istDay(), method: 'cash' }, S.ba));
  await ok(post('/supplier-payments/void', { requestId: rid(), paymentId: wrong.paymentId, reason: 'Typed twice' }, S.ba));
  s = (await ok(get(`/suppliers/${S.sup}`, S.ba))).supplier;
  assert.equal(s.paid_paise, 100000);
  assert.equal(s.due_paise, billed - 100000);
  const d = await ok(get(`/suppliers/${S.sup}`, S.admin));
  assert.ok(d.payments.some(p => p.voided_at && p.void_reason === 'Typed twice'));
  assert.equal(d.bills.find(b => b.id === S.bill).paid_paise, 100000);
});

test('RazorpayX: payouts naming the supplier are recorded automatically, others wait to be matched, reversals cancel', async () => {
  const bad = await fetch(API + '/webhooks/razorpayx', { method: 'POST', headers: { 'content-type': 'application/json', 'x-razorpay-signature': 'nope' }, body: '{}' });
  assert.equal(bad.status, 401);
  await ok(payoutHook('payout.processed', { id: 'pout_auto1', amount: 20000, status: 'processed', utr: 'UTR123', notes: { supplier_id: S.sup, bill_id: S.bill } }));
  await ok(payoutHook('payout.processed', { id: 'pout_auto1', amount: 20000, status: 'processed', utr: 'UTR123', notes: { supplier_id: S.sup } })); // retried: no double
  let s = (await ok(get(`/suppliers/${S.sup}`, S.ba))).supplier;
  assert.equal(s.paid_paise, 120000);

  await ok(payoutHook('payout.processed', { id: 'pout_loose', amount: 7000, status: 'processed', utr: 'UTR999', notes: {} }));
  assert.equal((await ok(get('/purchasing/summary', S.ba))).payouts_to_match, 1);
  await ok(post('/bank-payouts/match', { requestId: rid(), payoutId: 'pout_loose', supplierId: S.sup }, S.ba));
  await status(post('/bank-payouts/match', { requestId: rid(), payoutId: 'pout_loose', supplierId: S.sup }, S.ba), 409);
  assert.equal((await ok(get('/purchasing/summary', S.ba))).payouts_to_match, 0);

  await ok(payoutHook('payout.reversed', { id: 'pout_auto1', amount: 20000, status: 'reversed', notes: { supplier_id: S.sup } }));
  s = (await ok(get(`/suppliers/${S.sup}`, S.ba))).supplier;
  assert.equal(s.paid_paise, 107000);
});

test('cancel and close rules', async () => {
  const lines = [{ bookId: S.b1, quantity: 4, unitCostPaise: 15000 }];
  const a = (await ok(post('/purchase-orders/save', { requestId: rid(), supplierId: S.sup, locationId: S.godown, lines }, S.ba))).poId;
  await ok(post('/purchase-orders/cancel', { requestId: rid(), poId: a, note: 'Not needed' }, S.ba));
  await status(post('/purchase-orders/submit', { requestId: rid(), poId: a }, S.ba), 409);

  const b = (await ok(post('/purchase-orders/save', { requestId: rid(), supplierId: S.sup, locationId: S.godown, lines }, S.ba))).poId;
  await ok(post('/purchase-orders/submit', { requestId: rid(), poId: b }, S.ba));
  await ok(post('/purchase-orders/decide', { requestId: rid(), poId: b, approve: true }, S.admin));
  await ok(post('/purchase-orders/receive', { requestId: rid(), poId: b, billNo: 'SP/200', billDate: istDay(), lines: [{ bookId: S.b1, billedQty: 1, receivedQty: 1 }] }, S.ba));
  await status(post('/purchase-orders/cancel', { requestId: rid(), poId: b }, S.ba), 409);
  await status(post('/purchase-orders/close', { requestId: rid(), poId: b }, S.ba), 400);
  await ok(post('/purchase-orders/close', { requestId: rid(), poId: b, note: 'Supplier out of stock' }, S.ba));
  assert.equal((await ok(get(`/purchase-orders/${b}`, S.ba))).order.status, 'closed');
  const list = await ok(get('/purchase-orders?status=closed,cancelled', S.admin));
  assert.ok(list.some(o => o.id === a) && list.some(o => o.id === b));
});
