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

test('supplier GST details: GSTIN fills state and PAN; bad GSTIN refused; extra columns kept', async () => {
  const r = await ok(post('/suppliers/save', {
    requestId: rid(), name: 'Bag Works', gstin: '33agtpr2242q1zp', supplies: 'other', paymentTermsDays: 15, leadTimeDays: 19,
    msmeNo: 'UDYAM-TN-00-0000000', extra: [{ label: 'VAT TIN', value: '123' }, { label: '', value: 'dropped' }],
  }, S.ba));
  S.bags = r.supplierId;
  const s = (await ok(get(`/suppliers/${S.bags}`, S.ba))).supplier;
  assert.equal(s.gstin, '33AGTPR2242Q1ZP');
  assert.equal(s.state_code, '33');
  assert.equal(s.state_name, 'Tamil Nadu');
  assert.equal(s.pan, 'AGTPR2242Q');
  assert.equal(s.plan_lead_days, 19);
  assert.deepEqual(s.extra, [{ label: 'VAT TIN', value: '123' }]);
  await status(post('/suppliers/save', { requestId: rid(), name: 'Bad GST', gstin: '33AGTPR2242Q1Z' }, S.ba), 400);
  // Same state as ours (Andhra Pradesh, 37) → CGST + SGST later.
  S.local = (await ok(post('/suppliers/save', { requestId: rid(), name: 'Local Printer', gstin: '37AAATI0017P2ZL', supplies: 'both' }, S.ba))).supplierId;
});

test('items that are not books: ordered, received with GST and freight, never touch book stock', async () => {
  const lines = [{ itemName: 'Oxford jute bag', uom: 'Nos', hsn: '42021250', taxRateBps: 500, quantity: 100, unitCostPaise: 9000 }];
  const po = (await ok(post('/purchase-orders/save', { requestId: rid(), supplierId: S.bags, locationId: S.godown, lines }, S.ba))).poId;
  await status(post('/purchase-orders/save', { requestId: rid(), supplierId: S.bags, locationId: S.godown, lines: [...lines, { ...lines[0], itemName: 'OXFORD JUTE BAG' }] }, S.ba), 400);
  await ok(post('/purchase-orders/submit', { requestId: rid(), poId: po }, S.ba));
  await ok(post('/purchase-orders/decide', { requestId: rid(), poId: po, approve: true }, S.admin));
  const order = await ok(get(`/purchase-orders/${po}`, S.ba));
  assert.equal(order.order.total_paise, 945000);
  const before = await qtyAt(S.godown, S.b1);
  const r = await ok(post('/purchase-orders/receive', {
    requestId: rid(), poId: po, billNo: '145/2026-27', billDate: istDay(-19), receivedOn: istDay(), invoiceType: 'tax_invoice',
    transporter: 'VRL', lrNo: 'LR1', lrDate: istDay(-18), freightTerms: 'paid', freightPaise: 33000, roundOffPaise: -50,
    extra: [{ label: 'e-Way bill', value: '581803167207' }],
    lines: [{ itemName: 'oxford jute bag', billedQty: 100, receivedQty: 100, taxRateBps: 500 }],
  }, S.ba));
  assert.equal(r.status, 'received');
  assert.equal(r.goodsPaise, 900000);
  assert.equal(r.taxPaise, 45000);
  assert.equal(r.amountPaise, 900000 + 45000 + 33000 - 50);
  assert.equal(r.unitsAdded, 0);
  assert.equal(r.dueDate, istDay(-19 + 15));
  assert.equal(await qtyAt(S.godown, S.b1), before);
  const bill = (await ok(get(`/purchase-bills/${r.billId}`, S.ba))).bill;
  assert.equal(bill.igst_paise, 45000); // Tamil Nadu → IGST
  assert.equal(bill.lines[0].title, 'oxford jute bag');
  assert.equal(bill.transporter, 'VRL');
  const s = (await ok(get(`/suppliers/${S.bags}`, S.ba))).supplier;
  assert.equal(s.transit_days, 18);   // dispatch → checked in
  assert.equal(s.learned_lead_days, 0); // approved today, checked in today
  await assertLedgerInvariant();
});

test('bills without an order: old bill (no stock) and a small buy into stock; CGST + SGST for our state', async () => {
  const before = await qtyAt(S.godown, S.b2);
  const old = await ok(post('/purchase-bills/direct', {
    requestId: rid(), supplierId: S.local, billNo: 'OLD-1', billDate: istDay(-60), invoiceType: 'tax_invoice', addToStock: false,
    lines: [{ itemName: 'Pamphlet 10x7', uom: 'Nos', taxRateBps: 1800, billedQty: 1000, receivedQty: 1000, unitCostPaise: 212 }],
  }, S.ba));
  assert.equal(old.amountPaise, 212000 + 38160);
  const ob = (await ok(get(`/purchase-bills/${old.billId}`, S.ba))).bill;
  assert.equal(ob.kind, 'direct');
  assert.equal(ob.po_label, null);
  assert.equal(ob.cgst_paise, 19080);
  assert.equal(ob.sgst_paise, 19080);
  assert.equal(ob.overdue, true); // terms 0 days, 60 days ago, unpaid
  await status(post('/purchase-bills/direct', { requestId: rid(), supplierId: S.local, billNo: 'X-2', billDate: istDay(), addToStock: true,
    lines: [{ bookId: S.b2, billedQty: 1, receivedQty: 1 }] }, S.ba), 400); // stock needs a godown
  const buy = await ok(post('/purchase-bills/direct', {
    requestId: rid(), supplierId: S.local, locationId: S.godown, billNo: 'BOS-7', billDate: istDay(), invoiceType: 'bill_of_supply', addToStock: true,
    lines: [{ bookId: S.b2, billedQty: 4, receivedQty: 4, unitCostPaise: 30000, taxRateBps: 1800, supplierCode: 'ENG215' }],
  }, S.ba));
  assert.equal(buy.taxPaise, 0); // bill of supply: no GST even if a rate is typed
  assert.equal(buy.unitsAdded, 4);
  assert.equal(await qtyAt(S.godown, S.b2), before + 4);
  const d = await ok(get(`/suppliers/${S.local}`, S.ba));
  assert.equal(d.books.find(b => b.book_id === S.b2).supplier_code, 'ENG215');
  assert.ok(d.supplier.overdue_paise >= 250160);
  assert.ok((await ok(get('/purchasing/summary', S.ba))).overdue_bills >= 1);
  await status(post('/purchase-bills/direct', { requestId: rid(), supplierId: S.local, billNo: 'F', billDate: istDay(), receivedOn: istDay(2),
    lines: [{ itemName: 'x', billedQty: 1, receivedQty: 1 }] }, S.ba), 400); // checked in tomorrow?
  await assertLedgerInvariant();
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
