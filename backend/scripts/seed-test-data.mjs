#!/usr/bin/env node
// Adds TEST data to the LIVE server for the testing period, kept apart from real data:
//   Test Godown + Test Stall A/B/C, ten ₹1 books (SKU TST-001…010) and one ₹3,000 book for a single EMI test (TST-099),
//   stock received at the Test Godown and dispatched to the test stalls, and test accounts (t_…) linked only to test places.
// Real books, stalls, stock and staff are never touched. On launch day, dist/golive-reset.js removes all of this
// (and every test transaction). Test data is recognised by name: places 'Test …', usernames 't_…', SKUs 'TST-…' (src/golive-reset.ts).
//
// usage:  API_URL=https://api.brihatmridangavidyalaya.com ADMIN_USER=... ADMIN_PASS=... SEED_PASSWORD='...' node scripts/seed-test-data.mjs
// SEED_PASSWORD: the password every test account gets (8+ characters). Share it with testers privately.
import { randomUUID } from 'node:crypto';

const API = (process.env.API_URL || '').replace(/\/$/, '');
const { ADMIN_USER, ADMIN_PASS, SEED_PASSWORD } = process.env;
if (!API || !ADMIN_USER || !ADMIN_PASS || !SEED_PASSWORD) { console.error('Set API_URL, ADMIN_USER, ADMIN_PASS and SEED_PASSWORD'); process.exit(1); }
if (SEED_PASSWORD.length < 8) { console.error('SEED_PASSWORD must be 8+ characters'); process.exit(1); }

const rid = () => randomUUID();
let token = '';
async function call(method, path, body) {
  const res = await fetch(API + path, {
    method, headers: { 'content-type': 'application/json', ...(token ? { authorization: `Bearer ${token}` } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  let json; try { json = JSON.parse(text); } catch { json = text; }
  if (res.status >= 300) throw new Error(`${method} ${path} → ${res.status}: ${text.slice(0, 300)}`);
  return json;
}
const post = (p, b) => call('POST', p, b);
const get = (p) => call('GET', p);

token = (await post('/auth/login', { username: ADMIN_USER, password: ADMIN_PASS })).token;
const existing = (await get('/locations')).filter(l => /^Test (Godown|Stall [ABC])$/.test(l.name));
if (existing.length) { console.error(`Test places already exist (${existing.map(l => l.name).join(', ')}). Nothing done.`); process.exit(1); }
if ((await get('/books')).some(b => /^TST-\d+$/.test(b.sku))) { console.error('TST- books already exist. Nothing done.'); process.exit(1); }

console.log('Test places…');
const godown = (await post('/locations', { name: 'Test Godown', kind: 'godown' })).id;
const stalls = [];
for (const n of ['Test Stall A', 'Test Stall B', 'Test Stall C']) stalls.push((await post('/locations', { name: n, kind: 'stall' })).id);

console.log('Test books (₹1 each, plus one ₹3,000 book for EMI)…');
const languages = ['English', 'Telugu', 'Hindi', 'Tamil', 'Kannada'];
const books = [];
for (let i = 1; i <= 10; i++) {
  books.push((await post('/books', { sku: `TST-${String(i).padStart(3, '0')}`, title: `TEST Book ${i}`, language: languages[(i - 1) % 5], pricePaise: 100 })).id);
}
books.push((await post('/books', { sku: 'TST-099', title: 'TEST EMI Book (refund after test)', language: 'English', pricePaise: 300000 })).id);

console.log('Stock: 200 of each into Test Godown, 30 of each to every test stall…');
await post('/receipts/batch', { requestId: rid(), locationId: godown, supplier: 'TEST', lines: books.map(bookId => ({ bookId, quantity: 200 })) });
for (const s of stalls) {
  const t = await post('/transfers/batch', { requestId: rid(), sourceId: godown, destinationId: s, lines: books.map(bookId => ({ bookId, quantity: 30 })) });
  await post('/transfers/receive-all', { requestId: rid(), transferId: t.id });
}

console.log('Test accounts…');
const people = [
  ['t_auditor', 'auditor', 'Test Auditor', stalls],
  ['t_godown', 'godown_manager', 'Test Godown Keeper', [godown]],
  ['t_manager_a', 'stall_manager', 'Test Manager A', [stalls[0]]],
  ['t_manager_b', 'stall_manager', 'Test Manager B', [stalls[1]]],
  ['t_seller1', 'staff', 'Test Seller One', stalls],
  ['t_seller2', 'staff', 'Test Seller Two', stalls],
  ['t_seller3', 'staff', 'Test Seller Three', stalls],
  ['t_seller4', 'staff', 'Test Seller Four', stalls],
];
for (const [username, role, fullName, locationIds] of people) {
  await post('/staff', { username, password: SEED_PASSWORD, role, fullName, displayName: fullName, locationIds });
}

console.log(`\nDone: Test Godown, Test Stall A/B/C, ${books.length} TST- books, ${people.length} accounts (password = SEED_PASSWORD).`);
console.log('Usernames: ' + people.map(p => p[0]).join(', '));
console.log('Next: admin pins Test Stall A and B with "Pin here" where testers are; Stall C stays unpinned.');
console.log('On launch day: backup, then  node dist/golive-reset.js  (dry run) and  --confirm=GO-LIVE.');
