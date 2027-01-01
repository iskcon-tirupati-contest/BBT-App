// Quick Sell: the order of titles on a stall's Sell screen (old accounts, app sales up to yesterday, admin pins).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { db, rid, istDay, get, post, ok, status, login, adminLogin } from './helpers.mjs';

const S = {};
const order = async (stall = S.stall, token = S.seller) => (await ok(get('/stock', token))).filter(r => r.location_id === stall).sort((a, b) => a.sell_rank - b.sell_rank);
const names = async (stall, token) => (await order(stall, token)).map(r => r.title.slice(3));

test('setup: four titles at two stalls, an open shift', async () => {
  S.admin = await adminLogin();
  const place = async (name, kind) => (await ok(post('/locations', { name, kind }, S.admin))).id;
  S.godown = await place('Qs Godown', 'godown'); S.stall = await place('Qs Stall', 'stall'); S.other = await place('Qs Other', 'stall');
  for (const k of ['A', 'B', 'C', 'D']) S[k] = (await ok(post('/books', { sku: 'QS-' + k, title: 'Qs ' + k, language: 'Telugu', pricePaise: 10000 }, S.admin))).id;
  const lines = ['A', 'B', 'C', 'D'].map(k => ({ bookId: S[k], quantity: 50 }));
  for (const to of [S.stall, S.other]) {
    await ok(post('/receipts/batch', { requestId: rid(), locationId: S.godown, lines }, S.admin));
    const t = await ok(post('/transfers/batch', { requestId: rid(), sourceId: S.godown, destinationId: to, lines }, S.admin));
    await ok(post('/transfers/receive-all', { requestId: rid(), transferId: t.id }, S.admin));
  }
  const id = (await ok(post('/staff', { username: 'qs_seller', password: 'QsPass123456!', role: 'staff', locationIds: [S.stall, S.other] }, S.admin))).id;
  S.seller = await login('qs_seller', 'QsPass123456!');
  const now = Date.now();
  if (!(await db.query('SELECT 1 FROM incentive_rules')).rowCount) await ok(post('/incentive-rules', { requestId: rid(), rateBps: 400, effectiveFrom: '2026-01-01' }, S.admin));
  S.shift = (await ok(post('/shifts', { requestId: rid(), locationId: S.stall, businessDate: istDay(), startsAt: new Date(now - 3600e3).toISOString(), endsAt: new Date(now + 8 * 3600e3).toISOString() }, S.admin))).id;
  await ok(post('/shifts/members', { requestId: rid(), shiftId: S.shift, staffIds: [id] }, S.admin));
  await ok(post('/shifts/open', { requestId: rid(), shiftId: S.shift }, S.admin));
});

test('the old accounts set the first order; a stall without sales follows the others', async () => {
  assert.deepEqual(await names(), ['A', 'B', 'C', 'D']); // nothing known: by name
  await db.query('INSERT INTO stall_sales_history VALUES($1,$2,90,60),($1,$3,30,60)', [S.stall, S.C, S.B]);
  const rows = await order();
  assert.deepEqual(rows.map(r => [r.title, r.per_day, r.pinned]), [['Qs C', 1.5, false], ['Qs B', 0.5, false], ['Qs A', 0, false], ['Qs D', 0, false]]);
  assert.deepEqual(await names(S.other), ['C', 'B', 'A', 'D']);
});

test("today's sales do not move the order; they count from tomorrow, and a cancelled sale never does", async () => {
  const sell = q => ok(post('/sales', { requestId: rid(), locationId: S.stall, shiftId: S.shift, paymentMethod: 'cash', lines: [{ bookId: S.D, quantity: q }] }, S.seller));
  const s = await sell(40);
  assert.deepEqual(await names(), ['C', 'B', 'A', 'D']);
  await db.query("UPDATE sales SET created_at=created_at-interval '1 day' WHERE id=$1", [s.id]);
  const rows = await order();
  assert.equal(rows[0].title, 'Qs C'); // 1.5 a day for the 44 days before the app = 66 copies
  assert.deepEqual([rows[1].title, rows[1].per_day], ['Qs D', 0.89]);
  await db.query('UPDATE sales SET voided_at=now(), voided_by=seller_id, void_reason=$2 WHERE id=$1', [s.id, 'test']);
  assert.deepEqual(await names(), ['C', 'B', 'A', 'D']);
});

test('pins: admin only, first pinned first, this stall only, at most 12', async () => {
  const pin = (bookId, pinned = true, token = S.admin) => post('/stalls/pin', { requestId: rid(), locationId: S.stall, bookId, pinned }, token);
  await status(pin(S.D, true, S.seller), 403);
  await status(pin(rid()), 400);
  await status(pin(S.D, 'yes'), 400);
  await ok(pin(S.D)); await ok(pin(S.A)); await ok(pin(S.D));
  assert.deepEqual(await names(), ['D', 'A', 'C', 'B']);
  assert.equal((await order())[0].pinned, true);
  assert.deepEqual(await names(S.other), ['C', 'B', 'A', 'D']);
  await ok(pin(S.D, false));
  assert.deepEqual(await names(), ['A', 'C', 'B', 'D']);
  const extra = [];
  for (let i = 0; i < 12; i++) {
    const id = (await ok(post('/books', { sku: 'QS-X' + i, title: 'Qs X' + i, language: 'Hindi', pricePaise: 100 }, S.admin))).id;
    await db.query('INSERT INTO stock VALUES($1,$2,0)', [S.stall, id]);
    extra.push((await pin(id)).status);
  }
  assert.deepEqual([extra.filter(x => x < 300).length, extra.at(-1)], [11, 400]);
});

test('a seller asks for stock: the admin is told what and how many', async () => {
  const ask = (body, token = S.seller) => post('/stalls/ask-stock', { requestId: rid(), locationId: S.stall, ...body }, token);
  await status(ask({ lines: [] }), 400);
  await status(ask({ lines: [{ bookId: rid(), quantity: 5 }] }), 400);
  await status(ask({ locationId: S.godown, lines: [{ bookId: S.C, quantity: 5 }] }), 403);
  await ok(ask({ lines: [{ bookId: S.C, quantity: 20 }, { bookId: S.D, quantity: 5 }] }));
  const n = (await ok(get('/me/notifications', S.admin))).items.find(x => x.title === 'Qs Stall asks for 25 books');
  assert.match(n.body, /Qs C \(Telugu\) 20, 50 left; Qs D \(Telugu\) 5, \d+ left/);
});

test('my bills say how much of each was cash', async () => {
  await ok(post('/sales', { requestId: rid(), locationId: S.stall, shiftId: S.shift, paymentMethod: 'cash', lines: [{ bookId: S.B, quantity: 2 }] }, S.seller));
  const s = (await ok(get('/sales/mine', S.seller)))[0];
  assert.deepEqual([s.totalPaise, s.cashPaise, s.offlinePaise], [20000, 20000, 0]);
});

test('a full set may cost more than ten thousand rupees, up to one lakh', async () => {
  await ok(post('/books/price', { requestId: rid(), bookId: S.A, pricePaise: 1250000 }, S.admin));
  await ok(post('/books/offer-setup', { requestId: rid(), bookId: S.A, maxPricePaise: 1495900 }, S.admin));
  await status(post('/books/offer-setup', { requestId: rid(), bookId: S.A, maxPricePaise: 10000100 }, S.admin), 400);
  const b = (await ok(get('/books', S.admin))).find(x => x.id === S.A);
  assert.deepEqual([b.effective_price_paise, b.max_price_paise], [1250000, 1495900]);
});
