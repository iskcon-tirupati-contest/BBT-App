// End-to-end API scenarios against a throwaway DB (see run-local.sh).
// Tests run in order and share state: setup -> sell -> close -> ledger check.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import pg from 'pg';

const API = process.env.API_URL;
const db = new pg.Pool({ connectionString: process.env.DATABASE_URL });
const IST_MS = 5.5 * 3600e3;
const istDay = (offsetDays = 0) => new Date(Date.now() + IST_MS + offsetDays * 864e5).toISOString().slice(0, 10);

async function call(method, path, { token, body } = {}) {
  const res = await fetch(API + path, {
    method,
    headers: { 'content-type': 'application/json', ...(token ? { authorization: `Bearer ${token}` } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  let json; try { json = JSON.parse(text); } catch { json = text; }
  return { status: res.status, json };
}
const get = (path, token) => call('GET', path, { token });
const post = (path, body, token) => call('POST', path, { body, token });
async function ok(p) { const r = await p; assert.ok(r.status < 300, `expected 2xx, got ${r.status}: ${JSON.stringify(r.json)}`); return r.json; }
async function login(username, password) { return (await ok(post('/auth/login', { username, password }))).token; }
const rid = () => randomUUID();

const S = {}; // shared state

test('health and auth', async () => {
  assert.equal((await get('/health')).status, 200);
  assert.equal((await post('/auth/login', { username: 'test_admin', password: 'wrong-password' })).status, 401);
  S.admin = await login('TEST_ADMIN', 'TestAdminPass123!'); // username is case-insensitive
  assert.equal((await get('/me', S.admin)).json.role, 'super_admin');
});

test('expired sessions are purged on login', async () => {
  const { rows } = await db.query("SELECT id FROM staff WHERE username='test_admin'");
  await db.query("INSERT INTO sessions(token_hash,staff_id,expires_at) VALUES('expired-test',$1,now()-interval '1 hour')", [rows[0].id]);
  await login('test_admin', 'TestAdminPass123!');
  assert.equal((await db.query("SELECT 1 FROM sessions WHERE token_hash='expired-test'")).rowCount, 0);
});

test('setup: locations, books, stock, staff, QR, incentive rule', async () => {
  const a = S.admin;
  S.godown = (await ok(post('/locations', { name: 'T Godown', kind: 'godown' }, a))).id;
  S.stall = (await ok(post('/locations', { name: 'T Stall', kind: 'stall' }, a))).id;
  S.priced = (await ok(post('/books', { sku: 'T-001', title: 'Priced Book', language: 'English', pricePaise: 15000 }, a))).id;
  S.unpriced = (await ok(post('/books', { sku: 'T-002', title: 'Unpriced Book', language: 'Telugu', pricePaise: 0 }, a))).id;

  await ok(post('/receipts', { requestId: rid(), locationId: S.godown, bookId: S.priced, quantity: 100 }, a));
  await ok(post('/receipts', { requestId: rid(), locationId: S.godown, bookId: S.unpriced, quantity: 10 }, a));
  const t1 = await ok(post('/transfers', { requestId: rid(), sourceId: S.godown, destinationId: S.stall, bookId: S.priced, quantity: 20 }, a));
  const t2 = await ok(post('/transfers', { requestId: rid(), sourceId: S.godown, destinationId: S.stall, bookId: S.unpriced, quantity: 5 }, a));

  for (const [u, key] of [['t_seller1', 'seller1'], ['t_seller2', 'seller2']]) {
    S[key + 'Id'] = (await ok(post('/staff', { username: u, password: 'SellerPass1234!', role: 'staff', locationIds: [S.stall] }, a))).id;
    S[key] = await login(u, 'SellerPass1234!');
  }
  assert.equal((await post('/transfers', { requestId: rid(), sourceId: S.godown, destinationId: S.stall, bookId: S.priced, quantity: 1 }, S.seller1)).status, 403);

  await ok(post('/transfers/receive', { requestId: rid(), transferId: t1.id, bookId: S.priced, quantity: 20 }, S.seller1));
  await ok(post('/transfers/receive', { requestId: rid(), transferId: t2.id, bookId: S.unpriced, quantity: 5 }, S.seller1));
  assert.equal((await post('/transfers/receive', { requestId: rid(), transferId: t1.id, bookId: S.priced, quantity: 1 }, S.seller1)).status, 409);

  await ok(post('/payment-qr-codes', { requestId: rid(), qrIdentifier: 'T-QR-1', locationId: S.stall, purpose: 'books' }, a));
  S.qr = (await ok(get('/payment-qr-codes', S.seller1)))[0].id;
  // Other suites may already have seeded the unique effective_from date.
  if (!(await db.query('SELECT 1 FROM incentive_rules')).rowCount)
    await ok(post('/incentive-rules', { requestId: rid(), rateBps: 400, effectiveFrom: '2026-01-01' }, a));
});

test('sales are blocked until an open shift includes the seller', async () => {
  const now = Date.now();
  S.shift = (await ok(post('/shifts', { requestId: rid(), locationId: S.stall, businessDate: istDay(), startsAt: new Date(now - 3600e3).toISOString(), endsAt: new Date(now + 8 * 3600e3).toISOString() }, S.admin))).id;
  const sale = { requestId: rid(), locationId: S.stall, shiftId: S.shift, paymentMethod: 'cash', lines: [{ bookId: S.priced, quantity: 1 }] };
  assert.equal((await post('/sales', sale, S.seller1)).status, 409); // scheduled, not open
  await ok(post('/shifts/members', { requestId: rid(), shiftId: S.shift, staffIds: [S.seller1Id] }, S.admin));
  await ok(post('/shifts/open', { requestId: rid(), shiftId: S.shift }, S.admin));
  assert.equal((await post('/sales', { ...sale, requestId: rid() }, S.seller2)).status, 403); // assigned to stall, not to shift
});

test('cash sale, idempotent replay, request-id reuse conflict', async () => {
  const body = { requestId: rid(), locationId: S.stall, shiftId: S.shift, paymentMethod: 'cash', lines: [{ bookId: S.priced, quantity: 2 }] };
  const first = await ok(post('/sales', body, S.seller1));
  assert.equal(first.totalPaise, 30000);
  S.sale1 = first.id;
  assert.deepEqual(await ok(post('/sales', body, S.seller1)), first);
  assert.equal((await post('/sales', { ...body, lines: [{ bookId: S.priced, quantity: 3 }] }, S.seller1)).status, 409);
});

test('UPI sale requires a stall QR', async () => {
  const base = { locationId: S.stall, shiftId: S.shift, paymentMethod: 'upi', lines: [{ bookId: S.priced, quantity: 1 }] };
  assert.equal((await post('/sales', { ...base, requestId: rid(), qrCodeId: rid() }, S.seller1)).status, 400);
  assert.equal((await ok(post('/sales', { ...base, requestId: rid(), qrCodeId: S.qr }, S.seller1))).totalPaise, 15000);
});

test('insufficient stock and unpriced books are rejected without side effects', async () => {
  const before = (await db.query('SELECT quantity FROM stock WHERE location_id=$1 AND book_id=$2', [S.stall, S.priced])).rows[0].quantity;
  const r1 = await post('/sales', { requestId: rid(), locationId: S.stall, shiftId: S.shift, paymentMethod: 'cash', lines: [{ bookId: S.priced, quantity: 999 }] }, S.seller1);
  assert.equal(r1.status, 409);
  const r2 = await post('/sales', { requestId: rid(), locationId: S.stall, shiftId: S.shift, paymentMethod: 'cash', lines: [{ bookId: S.priced, quantity: 1 }, { bookId: S.unpriced, quantity: 1 }] }, S.seller1);
  assert.equal(r2.status, 400);
  assert.match(r2.json.message, /Selling price not configured for Unpriced Book/);
  const after = (await db.query('SELECT quantity FROM stock WHERE location_id=$1 AND book_id=$2', [S.stall, S.priced])).rows[0].quantity;
  assert.equal(after, before);
  assert.equal(before, 17);
});

test('sales/mine filters by IST calendar day, not UTC', async () => {
  // 2026-03-01 19:00Z is 2026-03-02 00:30 IST.
  await db.query("UPDATE sales SET created_at='2026-03-01T19:00:00Z' WHERE id=$1", [S.sale1]);
  const onIstDay = await ok(get('/sales/mine?from=2026-03-02&to=2026-03-02', S.seller1));
  const onUtcDay = await ok(get('/sales/mine?from=2026-03-01&to=2026-03-01', S.seller1));
  assert.ok(onIstDay.some(s => s.id === S.sale1));
  assert.ok(!onUtcDay.some(s => s.id === S.sale1));
  await db.query('UPDATE sales SET created_at=now() WHERE id=$1', [S.sale1]);
});

test('seller dashboard reflects today (IST)', async () => {
  const d = await ok(get(`/seller/dashboard?locationId=${S.stall}`, S.seller1));
  assert.equal(d.businessDate, istDay());
  assert.equal(d.shiftStatus, 'open');
  assert.equal(d.assigned, true);
  assert.equal(d.personalSalesTodayPaise, 45000);
  assert.equal(d.todayBooksDistributed, 3);
});

test('close shift allocates incentive; approval locks it', async () => {
  const r = await ok(post('/shifts/close', { requestId: rid(), shiftId: S.shift, countedCashPaise: 30000, declaredUpiPaise: 15000 }, S.admin));
  assert.equal(r.totalPaise, '45000');
  assert.equal(r.incentivePaise, '0'); // incentive is monthly now (payroll)
  assert.equal(r.creditEachPaise, '22500'); // 45000 ÷ 2, whatever the team size
  assert.equal(r.cashDifferencePaise, '0');
  await ok(post('/incentives/approve', { requestId: rid(), shiftId: S.shift }, S.admin));
  const est = await ok(get(`/incentives/estimate?shiftId=${S.shift}`, S.seller1));
  assert.equal(est.approved, true);
  assert.equal(est.allocatedSalesCreditPaise, 22500);
  assert.equal((await post('/sales', { requestId: rid(), locationId: S.stall, shiftId: S.shift, paymentMethod: 'cash', lines: [{ bookId: S.priced, quantity: 1 }] }, S.seller1)).status, 409);
});

test('future-dated price does not show as current; today-dated does', async () => {
  const price = async () => (await ok(get('/books', S.admin))).find(b => b.id === S.priced).effective_price_paise;
  await ok(post('/books/price', { requestId: rid(), bookId: S.priced, pricePaise: 99900, effectiveFrom: istDay(30) }, S.admin));
  assert.equal(await price(), 15000);
  await ok(post('/books/price', { requestId: rid(), bookId: S.priced, pricePaise: 20000, effectiveFrom: istDay() }, S.admin));
  assert.equal(await price(), 20000);
  const stockRow = (await ok(get('/stock', S.admin))).find(s => s.book_id === S.priced && s.location_id === S.stall);
  assert.equal(stockRow.effective_price_paise, 20000);
});

test('ledger invariant: stock equals sum of movements everywhere', async () => {
  const { rows } = await db.query(`SELECT s.location_id,s.book_id,s.quantity,COALESCE(SUM(m.delta),0)::int AS ledger
    FROM stock s LEFT JOIN inventory_movements m USING(location_id,book_id) GROUP BY 1,2,3`);
  assert.ok(rows.length > 0);
  for (const r of rows) assert.equal(r.quantity, r.ledger, `mismatch at ${r.location_id}/${r.book_id}`);
  const g = (await db.query('SELECT quantity FROM stock WHERE location_id=$1 AND book_id=$2', [S.godown, S.priced])).rows[0].quantity;
  assert.equal(g, 80);
});

test.after(() => db.end());
