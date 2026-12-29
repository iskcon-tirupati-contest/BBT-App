#!/usr/bin/env node
// Fills a fresh STAGING server with test data through the real API (same rules and stock ledger as production):
//   1 godown, 3 stalls, 50 priced books, stock received at the godown and dispatched to the stalls,
//   and one account per role. Shifts are NOT created: testers allocate them on day 2.
// Stalls are not GPS-pinned: testers pin them with "Pin here" (More → Stalls) where they will test.
//
// usage (on the server, after the staging API is running):
//   API_URL=https://staging-api.brihatmridangavidyalaya.com ADMIN_USER=... ADMIN_PASS=... SEED_PASSWORD='...' node scripts/seed-staging.mjs
// SEED_PASSWORD is the password every test account gets (8+ chars). Never run this against production:
// the script refuses the production URL and any server that already has books.
import { randomUUID } from 'node:crypto';

const API = (process.env.API_URL || '').replace(/\/$/, '');
const { ADMIN_USER, ADMIN_PASS, SEED_PASSWORD } = process.env;
if (!API || !ADMIN_USER || !ADMIN_PASS || !SEED_PASSWORD) {
  console.error('Set API_URL, ADMIN_USER, ADMIN_PASS and SEED_PASSWORD'); process.exit(1);
}
if (/\/\/api\.(krishnacontest\.org|brihatmridangavidyalaya\.com)/.test(API)) { console.error('Refusing to seed the PRODUCTION server'); process.exit(1); }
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

const health = await get('/health');
if (health.environment !== 'staging') { console.error(`Server says environment=${health.environment}; set BBT_ENV=staging on the staging API first`); process.exit(1); }
token = (await post('/auth/login', { username: ADMIN_USER, password: ADMIN_PASS })).token;
if ((await get('/books')).length > 0 && process.env.FORCE !== '1') { console.error('This server already has books. Seed only an empty staging database (FORCE=1 to override).'); process.exit(1); }

console.log('Locations…');
const godown = (await post('/locations', { name: 'Test Godown', kind: 'godown' })).id;
const stalls = [];
for (const n of ['Test Stall A', 'Test Stall B', 'Test Stall C']) stalls.push((await post('/locations', { name: n, kind: 'stall' })).id);

console.log('Incentive rule…');
await post('/incentive-rules', { requestId: rid(), rateBps: 0, effectiveFrom: '2020-01-01' }).catch(() => undefined);

console.log('Books…');
const languages = ['English', 'Telugu', 'Hindi', 'Tamil', 'Kannada'];
const titles = ['Bhagavad Gita As It Is', 'Srimad Bhagavatam Canto 1', 'Science of Self Realization', 'Krishna Book', 'Perfect Questions Perfect Answers',
  'Beyond Birth and Death', 'Journey of Self Discovery', 'Teachings of Lord Chaitanya', 'Nectar of Devotion', 'Sri Isopanishad'];
const books = [];
let n = 0;
for (const t of titles) for (const lang of languages) {
  n++;
  const price = [5000, 9900, 15000, 25000, 35000, 50000][n % 6];
  const b = await post('/books', { sku: `TST-${String(n).padStart(3, '0')}`, title: t, language: lang, pricePaise: price });
  books.push(b.id);
}

console.log('Stock: 100 of each title into the godown, 10 of each to every stall…');
await post('/receipts/batch', { requestId: rid(), locationId: godown, supplier: 'Test supplier', lines: books.map(bookId => ({ bookId, quantity: 100 })) });
for (const s of stalls) {
  const t = await post('/transfers/batch', { requestId: rid(), sourceId: godown, destinationId: s, lines: books.map(bookId => ({ bookId, quantity: 10 })) });
  await post('/transfers/receive-all', { requestId: rid(), transferId: t.id });
}

console.log('Accounts…');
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

console.log(`\nDone: 1 godown, 3 stalls, ${books.length} books, ${people.length} accounts (password = SEED_PASSWORD).`);
console.log('Usernames: ' + people.map(p => p[0]).join(', '));
console.log('Next: admin pins Test Stall A and B with "Pin here" where testers are; Stall C stays unpinned.');
