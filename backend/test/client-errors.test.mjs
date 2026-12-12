// App crash/error reports: accepted with or without login, grouped by fingerprint, visible to admin only.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { rid, get, post, ok, status, login, adminLogin } from './helpers.mjs';

const S = {};
const crash = (extra = {}) => ({
  kind: 'crash', message: 'java.lang.IllegalStateException: boom 42', screen: 'Sell',
  stack: 'java.lang.IllegalStateException: boom 42\n\tat com.iskcon.bbt.ui.screens.live.LiveSellTab.pay(LiveSellTab.kt:120)\n\tat android.os.Handler.dispatch(Handler.java:1)',
  appVersion: '2.9.1', versionCode: 30, device: 'Test Phone', android: '14', build: 'staging', occurredAt: new Date().toISOString(), ...extra,
});

test('setup', async () => {
  S.admin = await adminLogin();
  const loc = (await ok(post('/locations', { name: 'Err Stall', kind: 'stall' }, S.admin))).id;
  await ok(post('/staff', { username: 'err_seller', password: 'ErrPass123456!', role: 'staff', locationIds: [loc] }, S.admin));
  S.seller = await login('err_seller', 'ErrPass123456!');
});

test('reports are saved with or without login and grouped as one bug', async () => {
  assert.equal((await ok(post('/client-errors', crash()))).saved, 1); // before login
  assert.equal((await ok(post('/client-errors', { reports: [crash({ message: 'java.lang.IllegalStateException: boom 77' }), { kind: 'error', message: 'JSONException: no value' }] }, S.seller))).saved, 2);
  await status(post('/client-errors', { reports: [] }), 400);
  const r = await ok(get('/client-errors?days=1', S.admin));
  const boom = r.groups.find(g => g.message.includes('boom'));
  assert.equal(boom.count, 2); // numbers in the message don't split the group
  assert.equal(boom.kind, 'crash');
  assert.ok(r.crashes >= 2);
  assert.ok(r.groups.some(g => g.kind === 'error'));
  await status(get('/client-errors', S.seller), 403);
});

test('health says which environment it is', async () => {
  const h = await ok(get('/health'));
  assert.equal(h.environment, 'production'); // BBT_ENV unset in tests
  assert.ok(rid());
});
