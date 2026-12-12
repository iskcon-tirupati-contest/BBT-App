// Books section: create a title with price + barcode in one step, its page (details, prices, barcodes, stock), inactive list.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { rid, get, post, ok, status, login, adminLogin, istDay } from './helpers.mjs';

const S = {};

test('setup', async () => {
  S.admin = await adminLogin();
  S.godown = (await ok(post('/locations', { name: 'Books Godown', kind: 'godown' }, S.admin))).id;
  S.stall = (await ok(post('/locations', { name: 'Books Stall', kind: 'stall' }, S.admin))).id;
  await ok(post('/staff', { username: 'books_seller', password: 'BooksPass12345!', role: 'staff', locationIds: [S.stall] }, S.admin));
  S.seller = await login('books_seller', 'BooksPass12345!');
});

test('create with price and barcode, all or nothing', async () => {
  const r = await ok(post('/books/create', { requestId: rid(), sku: 'BK-001', title: 'Book Page Test', language: 'Telugu', pricePaise: 12500, barcode: '9788184952001' }, S.admin));
  S.book = r.book.id;
  assert.equal(r.barcode, '9788184952001');
  const hit = await ok(get('/barcodes/9788184952001', S.seller));
  assert.equal(hit.book_id, S.book);
  // Same SKU (any case) or a barcode already in use: refused, nothing created.
  await status(post('/books/create', { requestId: rid(), sku: 'bk-001', title: 'Dup', language: 'English' }, S.admin), 409);
  await status(post('/books/create', { requestId: rid(), sku: 'BK-002', title: 'Dup code', language: 'English', barcode: '9788184952001' }, S.admin), 409);
  assert.ok(!(await ok(get('/books', S.admin))).some(b => b.sku === 'BK-002'));
  // Without price or barcode is fine; sellers can't create.
  S.plain = (await ok(post('/books/create', { requestId: rid(), sku: 'BK-003', title: 'Plain', language: 'English' }, S.admin))).book.id;
  await status(post('/books/create', { requestId: rid(), sku: 'BK-004', title: 'Nope', language: 'English' }, S.seller), 403);
});

test('book page shows price history, barcodes and stock by place', async () => {
  await ok(post('/books/price', { requestId: rid(), bookId: S.book, pricePaise: 15000, effectiveFrom: istDay(10) }, S.admin));
  await ok(post('/barcodes', { requestId: rid(), bookId: S.book, code: 'BBT-SHELF-7' }, S.admin));
  await ok(post('/receipts/batch', { requestId: rid(), locationId: S.godown, lines: [{ bookId: S.book, quantity: 20 }] }, S.admin));
  const t = await ok(post('/transfers/batch', { requestId: rid(), sourceId: S.godown, destinationId: S.stall, lines: [{ bookId: S.book, quantity: 5 }] }, S.admin));
  await ok(post('/transfers/receive-all', { requestId: rid(), transferId: t.id }, S.admin));

  const d = await ok(get(`/books/${S.book}/detail`, S.admin));
  assert.equal(d.book.title, 'Book Page Test');
  assert.equal(d.book.effective_price_paise, 12500);
  assert.deepEqual(d.prices.map(p => [p.price_paise, p.upcoming]), [[15000, true], [12500, false]]);
  assert.deepEqual(d.barcodes.map(b => b.code).sort(), ['9788184952001', 'BBTSHELF7']);
  assert.ok(d.barcodes.every(b => b.removable));
  assert.deepEqual(d.stock.map(s => [s.name, s.quantity]), [['Books Godown', 15], ['Books Stall', 5]]);
  await status(get(`/books/${S.book}/detail`, S.seller), 403);
  await status(get(`/books/${rid()}/detail`, S.admin), 404);
});

test('cover photo: set, replace, refuse non-JPEG, remove', async () => {
  const jpeg = Buffer.concat([Buffer.from([0xff, 0xd8, 0xff, 0xe0]), Buffer.alloc(200, 7)]).toString('base64');
  const first = await ok(post('/books/cover', { requestId: rid(), bookId: S.book, photo: jpeg }, S.admin));
  assert.ok(first.coverId);
  assert.equal((await ok(get(`/books/${S.book}/detail`, S.admin))).book.cover_id, first.coverId);
  assert.equal((await ok(get('/books', S.admin))).find(b => b.id === S.book).cover_id, first.coverId);
  const second = await ok(post('/books/cover', { requestId: rid(), bookId: S.book, photo: jpeg }, S.admin));
  assert.notEqual(second.coverId, first.coverId);
  await status(post('/books/cover', { requestId: rid(), bookId: S.book, photo: Buffer.alloc(200, 1).toString('base64') }, S.admin), 400);
  await status(post('/books/cover', { requestId: rid(), bookId: S.book, photo: jpeg }, S.seller), 403);
  await ok(post('/books/cover', { requestId: rid(), bookId: S.book, photo: null }, S.admin));
  assert.equal((await ok(get(`/books/${S.book}/detail`, S.admin))).book.cover_id, null);
});

test('switched-off titles are listed separately and can come back', async () => {
  await ok(post('/books/update', { requestId: rid(), bookId: S.plain, active: false }, S.admin));
  assert.ok(!(await ok(get('/books', S.admin))).some(b => b.id === S.plain));
  assert.ok((await ok(get('/books/inactive', S.admin))).some(b => b.id === S.plain));
  await status(get('/books/inactive', S.seller), 403);
  await ok(post('/books/update', { requestId: rid(), bookId: S.plain, active: true }, S.admin));
  assert.ok((await ok(get('/books', S.admin))).some(b => b.id === S.plain));
});
