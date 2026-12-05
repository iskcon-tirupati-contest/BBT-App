// Phase 5: bulk barcode import, barcode coverage, bulk staff import.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { db, rid, get, post, ok, status, login, adminLogin } from './helpers.mjs';

const S = {};

test('setup', async () => {
  S.admin = await adminLogin();
  S.g = (await ok(post('/locations', { name: 'Ob Godown', kind: 'godown' }, S.admin))).id;
  S.st = (await ok(post('/locations', { name: 'Ob Stall', kind: 'stall' }, S.admin))).id;
  const book = async sku => (await ok(post('/books', { sku, title: `Ob ${sku}`, language: 'English', pricePaise: 5000 }, S.admin))).id;
  S.b1 = await book('OB-1'); S.b2 = await book('OB-2'); S.b3 = await book('OB-3');
  await ok(post('/receipts/batch', { requestId: rid(), locationId: S.g, lines: [{ bookId: S.b1, quantity: 5 }, { bookId: S.b3, quantity: 7 }] }, S.admin));
  await ok(post('/staff', { username: 'ob_gm', password: 'ObGodown12345!', role: 'godown_manager', locationIds: [S.g] }, S.admin));
  await ok(post('/staff', { username: 'ob_seller', password: 'ObSeller12345!', role: 'staff', locationIds: [S.st] }, S.admin));
  S.gm = await login('ob_gm', 'ObGodown12345!');
  S.seller = await login('ob_seller', 'ObSeller12345!');
});

test('barcode import links good rows and reports the rest', async () => {
  const rows = [
    { sku: 'OB-1', code: '890-1234-567890' },
    { sku: 'OB-2', code: 'ob2-code' },
    { sku: 'NOPE', code: '11112222' },
    { sku: 'OB-3', code: '8901234567890' }, // already OB-1's
    { sku: 'OB-1', code: '8901234567890' }, // same book again
    { sku: 'OB-2', code: '!!' },
  ];
  await status(post('/barcodes/import', { requestId: rid(), rows }, S.gm), 403);
  const r = await ok(post('/barcodes/import', { requestId: rid(), rows }, S.admin));
  assert.deepEqual([r.linked, r.already], [2, 1]);
  assert.deepEqual(r.skipped.map(s => [s.line, s.reason.split(' (')[0]]), [[3, 'Unknown SKU'], [4, 'Already linked to Ob OB-1'], [6, 'Invalid barcode']]);
  assert.equal((await ok(get('/barcodes/8901234567890', S.seller))).book_id, S.b1);
  assert.equal((await ok(get('/barcodes/OB2CODE', S.seller))).book_id, S.b2);
});

test('wrong links can be removed by admin or godown keeper', async () => {
  await ok(post('/barcodes', { requestId: rid(), bookId: S.b3, code: 'WRONG-777' }, S.gm));
  await status(post('/barcodes/unlink', { requestId: rid(), code: 'WRONG-777' }, S.seller), 403);
  const r = await ok(post('/barcodes/unlink', { requestId: rid(), code: 'wrong777' }, S.gm));
  assert.deepEqual([r.removed, r.bookId], [['WRONG777'], S.b3]);
  await status(get('/barcodes/WRONG777', S.seller), 404);
  await status(post('/barcodes/unlink', { requestId: rid(), code: 'WRONG777' }, S.admin), 404);
});

test('coverage lists stocked titles that still need a barcode', async () => {
  await status(get('/barcodes/coverage', S.seller), 403);
  const c = await ok(get('/barcodes/coverage', S.gm));
  assert.ok(c.missing.some(m => m.book_id === S.b3 && m.units === 7));
  assert.ok(!c.missing.some(m => m.book_id === S.b1));
  assert.ok(c.with_code >= 2 && c.stocked_with_code >= 1);
});

test('staff import is all-or-nothing with every problem reported', async () => {
  const bad = [
    { username: 'ob_new1', password: 'ObNewPass12345!', role: 'staff', locations: 'Ob Stall' },
    { username: 'ob_new1', password: 'short', role: 'cashier', locations: 'Nowhere' },
    { username: 'ob_seller', password: 'ObNewPass12345!', role: 'seller', locations: 'ob stall' },
  ];
  const r = await ok(post('/staff/import', { requestId: rid(), rows: bad }, S.admin));
  assert.equal(r.ok, false);
  assert.deepEqual(r.errors.map(e => e.line), [2, 3]);
  assert.match(r.errors[0].reason, /repeated in file.*password.*role.*unknown location/);
  assert.match(r.errors[1].reason, /already exists/);
  assert.equal((await db.query("SELECT 1 FROM staff WHERE username='ob_new1'")).rowCount, 0);

  const good = [
    { username: 'ob_new1', password: 'ObNewPass12345!', role: 'staff', displayName: 'New One', employeeCode: 'OB-E1', locations: 'Ob Stall' },
    { username: 'ob_new2', password: 'ObNewPass12345!', role: 'stall_manager', locations: ['OB STALL', 'Ob Godown'] },
  ];
  await status(post('/staff/import', { requestId: rid(), rows: good }, S.seller), 403);
  const g = await ok(post('/staff/import', { requestId: rid(), rows: good }, S.admin));
  assert.equal(g.ok, true);
  assert.deepEqual(g.created.map(c => [c.username, c.role, c.locations]), [['ob_new1', 'seller', 1], ['ob_new2', 'stall_manager', 2]]);
  assert.ok(await login('ob_new1', 'ObNewPass12345!'));
  const again = await ok(post('/staff/import', { requestId: rid(), rows: good }, S.admin));
  assert.equal(again.ok, false);
  assert.equal(again.errors.length, 3); // both usernames and the employee code already exist
});

test.after(() => db.end());
