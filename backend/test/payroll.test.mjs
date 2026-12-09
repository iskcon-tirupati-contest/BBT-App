// Payroll: shift credit = sales ÷ 2 for every member, monthly threshold, incentive % above it,
// per-employee salary/rate, payslip generation (only after the month), paid payslips kept on regenerate.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { db, rid, istDay, get, post, ok, status, login, adminLogin } from './helpers.mjs';

const S = {};
const lines = (...pairs) => pairs.map(([bookId, quantity]) => ({ bookId, quantity }));
const iso = (ms) => new Date(Date.now() + ms).toISOString();
const thisMonth = istDay().slice(0, 7);
const prevMonth = (() => { const [y, m] = thisMonth.split('-').map(Number); return m === 1 ? `${y - 1}-12` : `${y}-${String(m - 1).padStart(2, '0')}`; })();

test('setup: stall, stock, three sellers on one shift', async () => {
  S.admin = await adminLogin();
  S.godown = (await ok(post('/locations', { name: 'Pay Godown', kind: 'godown' }, S.admin))).id;
  S.stall = (await ok(post('/locations', { name: 'Pay Stall', kind: 'stall' }, S.admin))).id;
  S.book = (await ok(post('/books', { sku: 'PAY-1', title: 'Pay Gita', language: 'English', pricePaise: 25000 }, S.admin))).id;
  await ok(post('/receipts/batch', { requestId: rid(), locationId: S.godown, lines: lines([S.book, 10]) }, S.admin));
  const t = await ok(post('/transfers/batch', { requestId: rid(), sourceId: S.godown, destinationId: S.stall, lines: lines([S.book, 10]) }, S.admin));
  await ok(post('/transfers/receive-all', { requestId: rid(), transferId: t.id }, S.admin));
  const staff = async (u) => (await ok(post('/staff', { username: u, password: 'PayPass123456!', role: 'staff', locationIds: [S.stall] }, S.admin))).id;
  S.w1 = await staff('pay_w1'); S.w2 = await staff('pay_w2'); S.w3 = await staff('pay_w3');
  S.t1 = await login('pay_w1', 'PayPass123456!');
  if (!(await db.query('SELECT 1 FROM incentive_rules')).rowCount)
    await ok(post('/incentive-rules', { requestId: rid(), rateBps: 400, effectiveFrom: '2026-01-01' }, S.admin));
  S.shift = (await ok(post('/shifts', { requestId: rid(), locationId: S.stall, businessDate: istDay(), startsAt: iso(-3600e3), endsAt: iso(3600e3) }, S.admin))).id;
  await ok(post('/shifts/members', { requestId: rid(), shiftId: S.shift, staffIds: [S.w1, S.w2, S.w3] }, S.admin));
  await ok(post('/shifts/open', { requestId: rid(), shiftId: S.shift }, S.admin));
});

test('defaults: ₹15,000 salary, 15%, ₹1,50,000 threshold, ÷2; admin edits them', async () => {
  const s = await ok(get('/payroll/settings', S.admin));
  assert.deepEqual([s.defaultSalaryPaise, s.defaultIncentiveBps, s.thresholdPaise, s.creditDivisor], [1500000, 1500, 15000000, 2]);
  await status(get('/payroll/settings', S.t1), 403);
  await status(post('/payroll/settings', { requestId: rid(), thresholdPaise: 1 }, S.t1), 403);
  await status(post('/payroll/settings', { requestId: rid(), creditDivisor: 0 }, S.admin), 400);
  // Small threshold so a test sale crosses it.
  const n = await ok(post('/payroll/settings', { requestId: rid(), thresholdPaise: 10000 }, S.admin));
  assert.equal(n.thresholdPaise, 10000);
  // Per-employee: w2 earns ₹20,000 and 10%.
  await ok(post('/staff/pay', { requestId: rid(), staffId: S.w2, monthlySalaryPaise: 2000000, incentiveRateBps: 1000 }, S.admin));
  await status(post('/staff/pay', { requestId: rid(), staffId: S.w2, incentiveRateBps: 10001 }, S.admin), 400);
});

test('3 members sell ₹500: each is credited ₹250 (÷2), shown live before the shift closes', async () => {
  await ok(post('/sales', { requestId: rid(), locationId: S.stall, shiftId: S.shift, paymentMethod: 'cash', lines: lines([S.book, 2]) }, S.t1));
  const me = await ok(get('/payroll/me', S.t1));
  assert.equal(me.month, thisMonth);
  assert.equal(me.creditPaise, 25000);
  assert.equal(me.liveCreditPaise, 25000);
  assert.equal(me.excessPaise, 15000);
  assert.equal(me.incentivePaise, 2250); // 15% of ₹150
  assert.equal(me.salaryPaise, 1500000);
  assert.equal(me.eligible, true);
  const r = await ok(post('/shifts/close', { requestId: rid(), shiftId: S.shift, countedCashPaise: 50000, declaredUpiPaise: 0 }, S.admin));
  assert.equal(r.creditEachPaise, '25000');
  const credits = (await db.query('SELECT sales_credit_paise::int AS c FROM incentive_allocations WHERE shift_id=$1', [S.shift])).rows.map(x => x.c);
  assert.deepEqual(credits, [25000, 25000, 25000]);
});

test('below the threshold there is no incentive', async () => {
  await ok(post('/payroll/settings', { requestId: rid(), thresholdPaise: 15000000 }, S.admin));
  const me = await ok(get('/payroll/me', S.t1));
  assert.equal(me.closedCreditPaise, 25000);
  assert.equal(me.incentivePaise, 0);
  assert.equal(me.toThresholdPaise, 15000000 - 25000);
  assert.equal(me.eligible, false);
  await ok(post('/payroll/settings', { requestId: rid(), thresholdPaise: 10000 }, S.admin));
});

test('payslips only after the month; per-employee salary/rate; paid payslips survive regeneration', async () => {
  await status(post('/payroll/generate', { requestId: rid(), month: thisMonth }, S.admin), 409);
  // Move the closed shift into last month.
  await db.query('ALTER TABLE shifts DISABLE TRIGGER shift_status_guard');
  try {
    await db.query("UPDATE shifts SET business_date=(business_date - interval '1 month')::date, starts_at=starts_at - interval '1 month', ends_at=ends_at - interval '1 month' WHERE id=$1", [S.shift]);
  } finally { await db.query('ALTER TABLE shifts ENABLE TRIGGER shift_status_guard'); }
  const preview = await ok(get(`/payroll?month=${prevMonth}`, S.admin));
  assert.equal(preview.generated, null);
  assert.equal(preview.canGenerate, true);
  const g = await ok(post('/payroll/generate', { requestId: rid(), month: prevMonth }, S.admin));
  assert.ok(g.payslips >= 3);
  const list = await ok(get(`/payroll?month=${prevMonth}`, S.admin));
  assert.ok(list.generated && !list.generated.auto);
  const row = (id) => list.rows.find(r => r.staffId === id);
  assert.deepEqual([row(S.w1).creditPaise, row(S.w1).incentivePaise, row(S.w1).totalPaise], [25000, 2250, 1502250]);
  assert.deepEqual([row(S.w2).salaryPaise, row(S.w2).rateBps, row(S.w2).incentivePaise, row(S.w2).totalPaise], [2000000, 1000, 1500, 2001500]);
  assert.equal(row(S.w1).daysPresent, 1);
  // Seller sees their own payslip, not the list.
  const mine = await ok(get(`/payroll/me?month=${prevMonth}`, S.t1));
  assert.equal(mine.payslip.totalPaise, 1502250);
  await status(get(`/payroll?month=${prevMonth}`, S.t1), 403);
  // Pay w1, then change w1's salary and regenerate: w1's paid payslip stays, w3 picks up the new default.
  await ok(post('/payroll/paid', { requestId: rid(), month: prevMonth, staffIds: [S.w1] }, S.admin));
  await ok(post('/staff/pay', { requestId: rid(), staffId: S.w1, monthlySalaryPaise: 100 }, S.admin));
  await ok(post('/payroll/settings', { requestId: rid(), defaultSalaryPaise: 1600000 }, S.admin));
  await ok(post('/payroll/generate', { requestId: rid(), month: prevMonth }, S.admin));
  const again = await ok(get(`/payroll?month=${prevMonth}`, S.admin));
  const r2 = (id) => again.rows.find(r => r.staffId === id);
  assert.equal(r2(S.w1).salaryPaise, 1500000);
  assert.ok(r2(S.w1).paidAt);
  assert.equal(r2(S.w3).salaryPaise, 1600000);
  // Restore defaults for later test files.
  await ok(post('/payroll/settings', { requestId: rid(), defaultSalaryPaise: 1500000, thresholdPaise: 15000000 }, S.admin));
});
