// Phase 30: minimum/maximum price, free offers from the extra, donation, customer on the bill, returns and void.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { rid, istDay, get, post, ok, status, login, adminLogin, qtyAt } from './helpers.mjs';

const S = {};
const lines = (...pairs) => pairs.map(([bookId, quantity, priceChoice]) => ({ bookId, quantity, ...(priceChoice ? { priceChoice } : {}) }));
const sell = (body, token = S.seller) => post('/sales', { requestId: rid(), locationId: S.stall, shiftId: S.shift, paymentMethod: 'cash', ...body }, token);

test('setup: Gita 350-400, BTG 50, poster 5 at a stall with an open shift', async () => {
  S.admin = await adminLogin();
  S.godown = (await ok(post('/locations', { name: 'Of Godown', kind: 'godown' }, S.admin))).id;
  S.stall = (await ok(post('/locations', { name: 'Of Stall', kind: 'stall' }, S.admin))).id;
  const book = async (sku, title, pricePaise) => (await ok(post('/books', { sku, title, language: 'English', pricePaise }, S.admin))).id;
  S.gita = await book('OF-1', 'Of Gita', 35000);
  S.btg = await book('OF-2', 'Of BTG', 5000);
  S.poster = await book('OF-3', 'Of Poster', 500);
  const all = lines([S.gita, 20], [S.btg, 20], [S.poster, 20]);
  await ok(post('/receipts/batch', { requestId: rid(), locationId: S.godown, lines: all }, S.admin));
  const t = await ok(post('/transfers/batch', { requestId: rid(), sourceId: S.godown, destinationId: S.stall, lines: all }, S.admin));
  await ok(post('/transfers/receive-all', { requestId: rid(), transferId: t.id }, S.admin));
  const staff = async (username, role) => (await ok(post('/staff', { username, password: 'OfPass123456!', role, locationIds: [S.stall] }, S.admin))).id;
  const sellerId = await staff('of_seller', 'staff'), mgrId = await staff('of_mgr', 'stall_manager');
  S.seller = await login('of_seller', 'OfPass123456!');
  S.mgr = await login('of_mgr', 'OfPass123456!');
  const now = Date.now();
  S.shift = (await ok(post('/shifts', { requestId: rid(), locationId: S.stall, businessDate: istDay(), startsAt: new Date(now - 3600e3).toISOString(), endsAt: new Date(now + 8 * 3600e3).toISOString() }, S.admin))).id;
  await ok(post('/shifts/members', { requestId: rid(), shiftId: S.shift, staffIds: [sellerId, mgrId] }, S.admin));
  await ok(post('/shifts/open', { requestId: rid(), shiftId: S.shift }, S.admin));
});

test('admin sets the maximum price; it must be above the minimum; default offers exist', async () => {
  await status(sell({ lines: lines([S.gita, 1, 'max']) }), 409); // no maximum yet
  await status(post('/books/offer-setup', { requestId: rid(), bookId: S.gita, maxPricePaise: 35000 }, S.admin), 400);
  await status(post('/books/offer-setup', { requestId: rid(), bookId: S.gita, maxPricePaise: 40000 }, S.seller), 403);
  await ok(post('/books/offer-setup', { requestId: rid(), bookId: S.gita, maxPricePaise: 40000 }, S.admin));
  await ok(post('/books/offer-setup', { requestId: rid(), bookId: S.btg, offerItem: true }, S.admin));
  const row = (await ok(get('/stock', S.seller))).find(r => r.book_id === S.gita);
  assert.equal(row.max_price_paise, 40000);
  const books = await ok(get('/books', S.admin));
  assert.equal(books.find(b => b.id === S.btg).offer_item, true);
  assert.deepEqual(['OFFER-POSTER', 'OFFER-BTG'].map(sku => books.find(b => b.sku === sku)?.effective_price_paise), [500, 5000]);
});

test('minimum price: nothing extra, no offers allowed', async () => {
  const s = await ok(sell({ lines: lines([S.gita, 1, 'min']) }));
  assert.deepEqual([s.totalPaise, s.donationPaise, s.offerValuePaise], [35000, 0, 0]);
  await status(sell({ lines: lines([S.gita, 1]), offers: lines([S.poster, 1]) }), 400);
});

test('maximum price without offers: the whole extra is a donation', async () => {
  const s = await ok(sell({ lines: lines([S.gita, 2, 'max']) }));
  assert.deepEqual([s.totalPaise, s.donationPaise], [80000, 10000]);
});

test('offers use up the extra (n x 50), leave stock, and the rest is donation; customer and receipt', async () => {
  const [btg, poster] = [await qtyAt(S.stall, S.btg), await qtyAt(S.stall, S.poster)];
  await status(sell({ lines: lines([S.gita, 2, 'max']), offers: lines([S.btg, 2], [S.poster, 1]) }), 400); // 105 > 100
  await status(sell({ lines: lines([S.gita, 2, 'max']), customerPhone: '12345' }), 400);
  const s = await ok(sell({ lines: lines([S.gita, 2, 'max']), offers: lines([S.btg, 1], [S.poster, 2]), customerName: 'Test Customer', customerPhone: '+91 90000 00000' }));
  assert.deepEqual([s.totalPaise, s.offerValuePaise, s.donationPaise], [80000, 6000, 4000]);
  assert.equal(await qtyAt(S.stall, S.btg), btg - 1);
  assert.equal(await qtyAt(S.stall, S.poster), poster - 2);
  const r = await ok(get(`/sales/${s.id}/receipt`, S.seller));
  assert.deepEqual([r.customerName, r.customerPhone, r.offers.length], ['Test Customer', '9000000000', 2]);
  assert.match(r.text, /1 x Of BTG\s+FREE/);
  assert.match(r.text, /TOTAL\s+₹800/);
  assert.match(r.text, /Includes donation\s+₹40/);
  S.sale = s.id;
});

test('a discount is taken from the extra before anything counts as donation', async () => {
  const s = await ok(sell({ lines: lines([S.gita, 1, 'max']), discountPaise: 4000 }));
  assert.deepEqual([s.totalPaise, s.donationPaise], [36000, 1000]);
});

test('returns refund the minimum price', async () => {
  const r = await ok(post('/returns', { requestId: rid(), saleId: S.sale, shiftId: S.shift, lines: lines([S.gita, 1]), refundMethod: 'cash', reason: 'Duplicate' }, S.mgr));
  assert.equal(r.refundPaise, 35000);
});

test('the same title can be bought and given free; void puts both back', async () => {
  const before = await qtyAt(S.stall, S.btg);
  const s = await ok(sell({ lines: lines([S.gita, 1, 'max'], [S.btg, 1]), offers: lines([S.btg, 1]) }));
  assert.equal(await qtyAt(S.stall, S.btg), before - 2);
  const v = await ok(post('/sales/void', { requestId: rid(), saleId: s.id, reason: 'Wrong book' }, S.seller));
  assert.equal(v.refundPaise, 45000);
  assert.equal(await qtyAt(S.stall, S.btg), before);
});

test('sales summary totals donations and free items (voided sales excluded)', async () => {
  const t = (await ok(get(`/reports/sales-summary?from=${istDay()}&to=${istDay()}&locationId=${S.stall}`, S.admin))).totals;
  assert.equal(t.donation_paise, 10000 + 4000 + 1000);
  assert.equal(t.offer_value_paise, 6000);
});
