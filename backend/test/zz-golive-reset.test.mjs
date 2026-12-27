// Go-live reset (runs LAST: it wipes all history in the test database).
// Dry run changes nothing; the real run clears history, removes test places/books/accounts, keeps real setup,
// and records current stock as opening balance so the ledger still matches.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { db, rid, get, post, ok, login, adminLogin, assertLedgerInvariant } from './helpers.mjs';

const require = createRequire(import.meta.url);
const { goLiveReset } = require('../dist/golive-reset.js');
const S = {};
const n = async (sql, p = []) => Number((await db.query(sql, p)).rows[0].n);
const quiet = () => {};

test('setup: test places, a TST- book and test accounts next to the real data from earlier tests', async () => {
  S.admin = await adminLogin();
  S.godown = (await ok(post('/locations', { name: 'Test Godown', kind: 'godown' }, S.admin))).id;
  S.stall = (await ok(post('/locations', { name: 'Test Stall A', kind: 'stall' }, S.admin))).id;
  S.book = (await ok(post('/books', { sku: 'TST-001', title: 'TEST Book 1', language: 'English', pricePaise: 100 }, S.admin))).id;
  await ok(post('/receipts/batch', { requestId: rid(), locationId: S.godown, lines: [{ bookId: S.book, quantity: 50 }] }, S.admin));
  const t = await ok(post('/staff', { username: 't_godown', password: 'TestPass123456!', role: 'godown_manager', locationIds: [S.godown] }, S.admin));
  await ok(post('/staff/documents', { requestId: rid(), staffId: t.id, kind: 'photo', file: Buffer.concat([Buffer.from([0xff, 0xd8, 0xff]), Buffer.alloc(200)]).toString('base64') }, S.admin));
  S.realDocs = await n('SELECT count(*) AS n FROM staff_documents WHERE staff_id<>$1', [t.id]);
  S.before = {
    sales: await n('SELECT count(*) AS n FROM sales'),
    realStaff: await n("SELECT count(*) AS n FROM staff WHERE NOT username LIKE 't\\_%'"),
    realBooks: await n("SELECT count(*) AS n FROM books WHERE sku !~ '^TST-[0-9]+$'"),
    realUnits: await n("SELECT COALESCE(sum(s.quantity),0) AS n FROM stock s JOIN locations l ON l.id=s.location_id JOIN books b ON b.id=s.book_id WHERE l.name NOT LIKE 'Test %' AND b.sku !~ '^TST-'"),
  };
  assert.ok(S.before.sales > 0, 'earlier test files made sales');
});

test('dry run changes nothing', async () => {
  const r = await goLiveReset(process.env.DATABASE_URL, false, undefined, quiet);
  assert.equal(r.done, false);
  assert.equal(await n('SELECT count(*) AS n FROM sales'), S.before.sales);
  assert.equal(await n("SELECT count(*) AS n FROM locations WHERE name='Test Godown'"), 1);
});

test('real run: history gone, test data gone, real setup and stock kept, ledger matches', async () => {
  const r = await goLiveReset(process.env.DATABASE_URL, true, undefined, quiet);
  assert.equal(r.done, true);
  for (const t of ['sales', 'sale_payments', 'shifts', 'shift_attendance', 'incentive_allocations', 'payslips', 'transfers', 'goods_receipts', 'stock_counts', 'operation_requests', 'client_errors', 'login_codes'])
    assert.equal(await n(`SELECT count(*) AS n FROM ${t}`), 0, t);
  assert.equal(await n("SELECT count(*) AS n FROM locations WHERE name LIKE 'Test %'"), 0);
  assert.equal(await n("SELECT count(*) AS n FROM books WHERE sku ~ '^TST-[0-9]+$'"), 0);
  assert.equal(await n("SELECT count(*) AS n FROM staff WHERE username IN ('t_godown','t_seller1','t_seller2') AND active"), 0);
  assert.equal(await n("SELECT count(*) AS n FROM staff WHERE NOT username LIKE 't\\_%'"), S.before.realStaff);
  assert.equal(await n("SELECT count(*) AS n FROM books"), S.before.realBooks);
  assert.equal(await n('SELECT COALESCE(sum(quantity),0) AS n FROM stock'), S.before.realUnits);
  assert.equal(await n('SELECT count(*) AS n FROM payroll_settings'), 1);
  assert.equal(await n('SELECT count(*) AS n FROM staff_documents'), S.realDocs, 'only the documents of test accounts are removed');
  await assertLedgerInvariant();
  // The app still works.
  await ok(get('/books', await adminLogin()));
  assert.ok(login);
});
