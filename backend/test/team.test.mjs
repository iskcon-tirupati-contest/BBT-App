// Team feedback: full access, the stall manager who allocates people, stock changes with history, time extensions and reports.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { db, rid, istDay, get, post, ok, status, login, adminLogin, qtyAt, assertLedgerInvariant } from './helpers.mjs';

const S = {};
const PASS = 'TmPass123456!';
const photo = Buffer.concat([Buffer.from([0xff, 0xd8, 0xff, 0xe0]), Buffer.alloc(200, 7)]).toString('base64');
const fix = { latitude: 13.6, longitude: 79.4, accuracyM: 12 };
const iso = min => new Date(Date.now() + min * 60e3).toISOString();
const person = async (username, role, locationIds = []) => (await ok(post('/staff', { username, password: PASS, role, locationIds }, S.admin))).id;
const adjust = (body, token = S.admin) => post('/adjustments', { requestId: rid(), reason: 'correction', notes: 'Test', ...body }, token);
const moveShift = async (id, sql) => {
  await db.query('ALTER TABLE shifts DISABLE TRIGGER shift_status_guard');
  try { await db.query(`UPDATE shifts SET ${sql} WHERE id=$1`, [id]); } finally { await db.query('ALTER TABLE shifts ENABLE TRIGGER shift_status_guard'); }
};

test('setup', async () => {
  S.admin = await adminLogin();
  S.godown = (await ok(post('/locations', { name: 'Tm Godown', kind: 'godown' }, S.admin))).id;
  S.stall = (await ok(post('/locations', { name: 'Tm Stall', kind: 'stall' }, S.admin))).id;
  S.gita = (await ok(post('/books', { sku: 'TM-1', title: 'Tm Gita', language: 'English', pricePaise: 30000 }, S.admin))).id;
  S.sip = (await ok(post('/books', { sku: 'TM-2', title: 'Tm Isopanisad', language: 'Telugu', pricePaise: 5000 }, S.admin))).id;
  await ok(post('/receipts/batch', { requestId: rid(), locationId: S.godown, supplier: 'Tm Printers', lines: [{ bookId: S.gita, quantity: 100 }, { bookId: S.sip, quantity: 60 }] }, S.admin));
  S.sellerId = await person('tm_seller', 'seller', [S.stall]);
  S.otherId = await person('tm_other', 'seller', []);
  S.keeperId = await person('tm_keeper', 'godown_manager', [S.godown]);
  S.vijayId = await person('tm_vijay', 'allocation_manager');
  for (const n of ['seller', 'keeper', 'vijay']) S[n] = await login('tm_' + n, PASS);
  if (!(await db.query('SELECT 1 FROM incentive_rules')).rowCount) await ok(post('/incentive-rules', { requestId: rid(), rateBps: 400, effectiveFrom: '2026-01-01' }, S.admin));
});

test('full access: all sections like a super admin, but only the super admin gives it or takes it back', async () => {
  await status(get('/reports/staff', S.keeper), 403);
  await status(post('/staff/full-access', { requestId: rid(), staffId: S.keeperId, fullAccess: true }, S.keeper), 403);
  await ok(post('/staff/full-access', { requestId: rid(), staffId: S.keeperId, fullAccess: true }, S.admin));
  const me = await ok(get('/me', S.keeper));
  assert.deepEqual([me.role, me.realRole], ['super_admin', 'godown_manager']);
  assert.equal((await ok(post('/auth/login', { username: 'tm_keeper', password: PASS }))).role, 'super_admin');
  await ok(get('/reports/staff', S.keeper));
  assert.equal((await ok(get('/staff', S.keeper))).find(s => s.id === S.keeperId).full_access, true);
  await status(post('/staff/full-access', { requestId: rid(), staffId: S.sellerId, fullAccess: true }, S.keeper), 403);
  await ok(post('/staff/full-access', { requestId: rid(), staffId: S.keeperId, fullAccess: false }, S.admin));
  await status(get('/reports/staff', S.keeper), 403);
  assert.equal((await ok(get('/me', S.keeper))).role, 'godown_manager');
});

test('the stall manager sees the staff and allocates them to any stall, and nothing else', async () => {
  const staff = await ok(get('/staff', S.vijay));
  const other = staff.find(s => s.id === S.otherId);
  assert.ok(other && !('present_address' in other) && !('incentive_rate_bps' in other));
  assert.ok(!staff.some(s => s.role === 'godown_manager'));
  assert.ok((await ok(get('/locations', S.vijay))).some(l => l.id === S.stall));
  const r = await ok(post('/shifts/allocate', { requestId: rid(), locationId: S.stall, businessDate: istDay(1), startsAt: iso(1440), endsAt: iso(1500), staffIds: [S.otherId] }, S.vijay));
  assert.deepEqual(r.staffIds, [S.otherId]);
  assert.ok((await ok(get('/shifts', S.vijay))).some(s => s.id === r.shiftId));
  await ok(post('/shifts/members', { requestId: rid(), shiftId: r.shiftId, staffIds: [] }, S.vijay));
  for (const path of ['/stock?', '/reports/staff', '/reports/books', '/reports/stall-days', '/extensions', '/adjustments', '/suppliers', '/attendance', `/staff/${S.sellerId}/profile`]) {
    const x = await get(path, S.vijay);
    assert.ok(x.status === 403 || (x.status === 200 && Array.isArray(x.json) && !x.json.length), `${path} ${x.status}`);
  }
  await status(adjust({ locationId: S.stall, lines: [{ bookId: S.gita, delta: 1 }] }, S.vijay), 403);
  await status(post('/shifts/close', { requestId: rid(), shiftId: r.shiftId, countedCashPaise: 0, declaredUpiPaise: 0 }, S.vijay), 403);
});

test('stock of a stall: add from the godown, set a quantity, clear all; the history says who, from what, to what', async () => {
  await ok(adjust({ locationId: S.stall, counterpartId: S.godown, lines: [{ bookId: S.gita, delta: 20 }, { bookId: S.sip, delta: 10 }] }));
  assert.deepEqual([await qtyAt(S.stall, S.gita), await qtyAt(S.godown, S.gita)], [20, 80]);
  await status(adjust({ locationId: S.stall, counterpartId: S.godown, lines: [{ bookId: S.gita, delta: 81 }] }), 409);
  await status(adjust({ locationId: S.stall, lines: [{ bookId: S.gita, to: 15, seen: 19 }] }), 409);
  await ok(adjust({ locationId: S.stall, lines: [{ bookId: S.gita, to: 15, seen: 20 }], notes: 'Counted again' }));
  assert.equal(await qtyAt(S.stall, S.gita), 15);
  await status(adjust({ locationId: S.stall, lines: [{ bookId: S.gita, to: 15 }] }), 400);
  await status(adjust({ locationId: S.stall, lines: [{ bookId: S.gita, to: -1 }] }), 400);
  const [last] = await ok(get(`/adjustments?locationId=${S.stall}`, S.admin));
  assert.deepEqual([last.lines[0].from, last.lines[0].to, last.notes, last.created_by_username], [20, 15, 'Counted again', 'test_admin']);
  await ok(adjust({ locationId: S.stall, counterpartId: S.godown, clear: true }));
  assert.deepEqual([await qtyAt(S.stall, S.gita), await qtyAt(S.stall, S.sip), await qtyAt(S.godown, S.gita), await qtyAt(S.godown, S.sip)], [0, 0, 95, 60]);
  await status(adjust({ locationId: S.stall, clear: true }), 400);
  assert.equal((await ok(get(`/adjustments?locationId=${S.godown}`, S.admin)))[0].counterpart_name, 'Tm Godown');
  await ok(adjust({ locationId: S.stall, counterpartId: S.godown, lines: [{ bookId: S.gita, delta: 20 }] }));
  await assertLedgerInvariant();
});

test('supplier names are suggested, without their details; the godown adds a new title without a price', async () => {
  const names = await ok(get('/suppliers/names', S.keeper));
  assert.ok(names.includes('Tm Printers') && names.every(n => typeof n === 'string'));
  await status(get('/suppliers/names', S.seller), 403);
  await status(post('/books/create', { requestId: rid(), sku: 'TM-3', title: 'Tm New', language: 'Hindi', pricePaise: 100 }, S.keeper), 403);
  await ok(post('/books/create', { requestId: rid(), sku: 'TM-3', title: 'Tm New', language: 'Hindi' }, S.keeper));
  await status(post('/books/create', { requestId: rid(), sku: 'TM-4', title: 'Tm New', language: 'Hindi' }, S.seller), 403);
});

test('a purchase order without a rate takes the known price and does not wipe it', async () => {
  const sup = (await ok(post('/suppliers/save', { requestId: rid(), name: 'Tm Supplier' }, S.admin)));
  const supplierId = sup.supplierId ?? sup.id;
  const save = line => ok(post('/purchase-orders/save', { requestId: rid(), supplierId, locationId: S.godown, lines: [{ bookId: S.gita, quantity: 5, ...line }] }, S.admin));
  await save({ unitCostPaise: 12000 });
  const second = await save({});
  assert.equal((await ok(get(`/purchase-orders/${second.poId}`, S.admin))).lines[0].unit_cost_paise, 12000);
  await save({ unitCostPaise: 0 });
  assert.equal((await ok(get(`/suppliers/${supplierId}`, S.admin))).books[0].cost_paise, 12000);
});

test('more time on a shift: asked once, decided by the admin, counted only as far as worked', async () => {
  S.shift = (await ok(post('/shifts/allocate', { requestId: rid(), locationId: S.stall, businessDate: istDay(), startsAt: iso(-60), endsAt: iso(2), staffIds: [S.sellerId] }, S.admin))).shiftId;
  await ok(post('/attendance/checkin', { requestId: rid(), shiftId: S.shift, photo, ...fix }, S.seller));
  const ask = (minutes, token = S.seller) => post('/me/extensions', { requestId: rid(), shiftId: S.shift, minutes, reason: 'Festival crowd' }, token);
  await status(ask(60, S.keeper), 403);
  await status(ask(2), 400);
  const e = await ok(ask(30));
  await status(ask(30), 409);
  assert.equal((await ok(get('/attendance/me', S.seller))).shifts[0].extension.status, 'pending');
  assert.equal((await ok(get('/extensions?status=pending', S.admin)))[0].reason, 'Festival crowd');
  await status(post('/extensions/decide', { requestId: rid(), extensionId: e.id, approve: true }, S.seller), 403);
  await ok(post('/extensions/decide', { requestId: rid(), extensionId: e.id, approve: true, minutes: 20 }, S.admin));
  await status(post('/extensions/decide', { requestId: rid(), extensionId: e.id, approve: false }, S.admin), 409);
  const titles = async t => (await ok(get('/me/notifications', t))).items.map(n => n.title);
  assert.equal((await titles(S.seller))[0], 'Extra time approved: 20 min');
  assert.deepEqual((await titles(S.keeper)).slice(0, 3), ['tm_seller: extra time approved', 'tm_seller asks for 30 min more', 'Tm Stall is open']);
});

test('reports: stall per day, staff, own day with bills, books', async () => {
  const sale = await ok(post('/sales', { requestId: rid(), locationId: S.stall, shiftId: S.shift, paymentMethod: 'cash', lines: [{ bookId: S.gita, quantity: 2 }] }, S.seller));
  assert.ok(sale.id);
  assert.match((await ok(get('/me/notifications', S.keeper))).items[0].title, /^Sale at Tm Stall: ₹600$/);
  await moveShift(S.shift, "ends_at=now()-interval '12 minutes'");
  await ok(post('/attendance/checkout', { requestId: rid(), shiftId: S.shift, photo, ...fix, countedCashPaise: 60000, declaredUpiPaise: 0 }, S.seller));
  const closed = (await ok(get('/me/notifications', S.keeper))).items[0];
  assert.equal(closed.title, 'Tm Stall is closed');
  assert.match(closed.body, /^2 books sold, ₹600\. Books to pack/);

  const day = istDay(), r = await ok(get(`/reports/stall-days?from=${day}&to=${day}&locationId=${S.stall}`, S.admin));
  assert.equal(r.days.length, 1);
  const d = r.days[0], p = d.people[0];
  assert.deepEqual([d.sales, d.booksSold, d.cashPaise, d.netPaise, d.stockEnd, d.closings[0].countedCashPaise], [1, 2, 60000, 60000, 18, 60000]);
  assert.deepEqual([p.name, p.status, p.salesPaise, p.approvedMinutes], ['tm_seller', 'present', 60000, 20]);
  assert.ok(p.extraMinutes >= 11 && p.extraMinutes <= 13 && p.checkinPhotoId && p.checkoutPhotoId);
  const gita = r.books.find(b => b.bookId === S.gita);
  assert.deepEqual([gita.sold, gita.left], [2, 18]);
  assert.ok((await ok(get(`/reports/stall-days?from=${day}`, S.admin))).days.length >= 1);

  const mine = await ok(get(`/me/report?from=${day}&to=${day}`, S.seller));
  assert.deepEqual([mine.totals.sales, mine.totals.books, mine.totals.salesPaise, mine.totals.daysPresent, mine.totals.daysAbsent], [1, 2, 60000, 1, 0]);
  assert.deepEqual([mine.bills[0].paise, mine.bills[0].lines[0].quantity, mine.books[0].quantity], [60000, 2, 2]);
  // Their day as a table, and how the stall's total is shared.
  assert.deepEqual(mine.days[0].titles.map(t => [t.bookId, t.quantity, t.pricePaise, t.paise, t.free]), [[S.gita, 2, 30000, 60000, false]]);
  assert.deepEqual([mine.days[0].teamPaise, mine.days[0].creditPaise, mine.days[0].monthCreditPaise, mine.days[0].shifts[0].teamPaise], [60000, 60000 / mine.creditDivisor, 60000 / mine.creditDivisor, 60000]);
  // One day also says which book was sold at which stall; a longer period does not.
  assert.deepEqual(mine.stalls.map(s => [s.locationName, s.sales, s.books, s.salesPaise, s.discountPaise, s.titles.map(x => [x.bookId, x.quantity, x.paise, x.free])]), [['Tm Stall', 1, 2, 60000, 0, [[S.gita, 2, 60000, false]]]]);
  assert.equal((await ok(get(`/me/report?from=${istDay(-3)}&to=${day}`, S.seller))).stalls, null);
  assert.deepEqual([mine.totals.discountPaise, mine.totals.teamPaise, mine.rateBps > 0], [0, 60000, true]);
  await status(get(`/reports/staff/${S.sellerId}`, S.seller), 403);

  // The day's incentive follows the monthly rule: only credit above the threshold earns.
  await db.query('ALTER TABLE incentive_allocations DISABLE TRIGGER USER');
  await db.query('UPDATE incentive_allocations SET sales_credit_paise=(SELECT threshold_paise+1000000 FROM payroll_settings) WHERE staff_id=$1', [S.sellerId]);
  await db.query('ALTER TABLE incentive_allocations ENABLE TRIGGER USER');
  const rate = (await db.query('SELECT coalesce(incentive_rate_bps, default_incentive_bps) AS r FROM staff, payroll_settings WHERE staff.id=$1', [S.sellerId])).rows[0].r;
  const one = await ok(get(`/reports/staff/${S.sellerId}?from=${day}&to=${day}`, S.admin));
  assert.equal(one.days[0].incentivePaise, 1000000 * rate / 10000);
  const row = (await ok(get(`/reports/staff?from=${day}&to=${day}`, S.admin))).rows.find(x => x.staffId === S.sellerId);
  assert.deepEqual([row.incentivePaise, row.incentiveTillNowPaise, row.salesPaise, row.daysPresent], [one.totals.incentivePaise, one.totals.incentiveTillNowPaise, 60000, 1]);

  const books = await ok(get(`/reports/books?from=${day}&to=${day}&locationId=${S.stall}`, S.admin));
  const b = books.rows.find(x => x.bookId === S.gita);
  assert.deepEqual([b.sold, b.salesPaise, b.stallQty, b.godownQty], [2, 60000, 18, 75]);
  await status(get('/reports/books?from=2024-01-01&to=2026-01-01', S.admin), 400);
});

test('a person whose profile is still empty can change their own password', async () => {
  await person('tm_newpw', 'seller');
  const t = await login('tm_newpw', PASS), change = body => post('/me/profile', { requestId: rid(), ...body }, t);
  await status(change({ newPassword: 'Another123456!', currentPassword: 'wrong-one-1' }), 400);
  await ok(change({ newPassword: 'Another123456!', currentPassword: PASS }));
  await login('tm_newpw', 'Another123456!');
  await status(post('/auth/login', { username: 'tm_newpw', password: PASS }), 401);
  await status(change({ mobile: '9000000123' }), 400); // the profile itself still needs a name
});

test('the super admin opens and closes a shift for someone, and only one can be open at a stall', async () => {
  const stall = (await ok(post('/locations', { name: 'Tm Second Stall', kind: 'stall' }, S.admin))).id;
  const who = await person('tm_helped', 'seller', [stall]);
  const make = async (from, to) => (await ok(post('/shifts/allocate', { requestId: rid(), locationId: stall, businessDate: istDay(), startsAt: iso(from), endsAt: iso(to), staffIds: [who] }, S.admin))).shiftId;
  const first = await make(-30, 30), second = await make(40, 90);
  await status(post('/shifts/open', { requestId: rid(), shiftId: first }, S.vijay), 403);
  await ok(post('/shifts/open', { requestId: rid(), shiftId: first }, S.admin));
  const row = (await db.query('SELECT status, opened_at FROM shifts WHERE id=$1', [first])).rows[0];
  assert.equal(row.status, 'open');
  assert.ok(row.opened_at, 'the time of opening is kept');
  await status(post('/shifts/open', { requestId: rid(), shiftId: second }, S.admin), 409);
  assert.equal((await ok(get('/attendance/expected/' + first, S.admin))).expectedCashPaise, 0);
  await ok(post('/shifts/close', { requestId: rid(), shiftId: first, countedCashPaise: 0, declaredUpiPaise: 0, notes: 'Phone dead' }, S.admin));
  assert.equal((await db.query('SELECT status FROM shifts WHERE id=$1', [first])).rows[0].status, 'closed');
});

test('book details carry what the online store shows, also before the book has a price', async () => {
  const id = (await ok(post('/books/create', { requestId: rid(), sku: 'TM-9', title: 'Tm Unpriced', language: 'English', pricePaise: 0 }, S.admin))).book.id;
  await ok(post('/shop/admin/books', { requestId: rid(), bookId: id, featured: true, description: 'Soon' }, S.admin));
  const { book } = await ok(get(`/books/${id}/detail`, S.admin));
  assert.deepEqual([book.shop_featured, book.description], [true, 'Soon']);
});
