#!/usr/bin/env node
// Loads suppliers (GST, bank details, usual delivery days, the books they supply with their part numbers and cost)
// from a private JSON file into the app, through the normal API, so every check the app does still applies.
//
// The file holds CONFIDENTIAL bank details. Keep it in the git-ignored data/ folder and run this from your own
// computer: the details go only to your own server over HTTPS, never into git.
//
// usage (dry run, shows what would happen):
//   API_URL=https://api.brihatmridangavidyalaya.com ADMIN_USER=... ADMIN_PASS=... node backend/scripts/import-suppliers.mjs data/suppliers-private.json
// add --apply to really create the suppliers. Suppliers that already exist (same name) are left as they are;
// their book lists are still filled in. Books are matched to the catalogue by SKU = supplier code, else by
// title + language; anything not matched is listed so the BBT admin can link it in the app.
import { readFileSync } from 'node:fs';
import { randomUUID } from 'node:crypto';

const file = process.argv.find(a => a.endsWith('.json'));
const apply = process.argv.includes('--apply');
const API = (process.env.API_URL || '').replace(/\/$/, '');
const { ADMIN_USER, ADMIN_PASS } = process.env;
if (!file || !API || !ADMIN_USER || !ADMIN_PASS) { console.error('usage: API_URL=… ADMIN_USER=… ADMIN_PASS=… node import-suppliers.mjs <file.json> [--apply]'); process.exit(1); }

let token = '';
async function call(method, path, body) {
  const res = await fetch(API + path, {
    method, headers: { 'content-type': 'application/json', ...(token ? { authorization: `Bearer ${token}` } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  let json; try { json = JSON.parse(text); } catch { json = text; }
  if (res.status >= 300) throw new Error(`${method} ${path} → ${res.status}: ${String(json?.message ?? text).slice(0, 300)}`);
  return json;
}

const norm = (s) => String(s || '').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/[^a-z0-9]+/g, ' ').trim();
const FIELDS = ['groupName', 'contactPerson', 'phone', 'email', 'website', 'address', 'gstin', 'pan', 'stateCode', 'msmeNo', 'lutNo',
  'bankAccountName', 'bankAccountNumber', 'bankIfsc', 'bankName', 'bankBranch', 'upiId', 'supplies', 'paymentTermsDays', 'leadTimeDays', 'extra', 'notes'];

const data = JSON.parse(readFileSync(file, 'utf8'));
token = (await call('POST', '/auth/login', { username: ADMIN_USER, password: ADMIN_PASS })).token;
const existing = new Map((await call('GET', '/suppliers')).map(s => [s.name.toLowerCase(), s.id]));
const books = await call('GET', '/books');
const bySku = new Map(books.map(b => [String(b.sku).toLowerCase(), b]));
const byTitle = new Map(books.map(b => [norm(b.title) + '|' + norm(b.language), b]));

console.log(apply ? 'APPLYING' : 'DRY RUN (add --apply to save)');
const unmatched = [];
for (const s of data.suppliers || []) {
  let id = existing.get(s.name.toLowerCase());
  if (id) console.log(`= ${s.name}: already in the app, details left as they are`);
  else {
    const body = { requestId: randomUUID(), name: s.name };
    for (const k of FIELDS) if (s[k] !== undefined && s[k] !== '') body[k] = s[k];
    if (apply) id = (await call('POST', '/suppliers/save', body)).supplierId;
    console.log(`+ ${s.name}${s.gstin ? ' (GSTIN ' + s.gstin + ')' : ''}${s.bankAccountNumber ? ', bank details included' : ''}`);
  }
  const lines = [];
  for (const b of s.books || []) {
    const hit = (b.code && bySku.get(b.code.toLowerCase())) || byTitle.get(norm(b.title) + '|' + norm(b.language));
    if (!hit) { unmatched.push(`${s.name}: ${b.code ? b.code + ' ' : ''}${b.title} (${b.language}) ₹${(b.costPaise / 100).toFixed(2)}`); continue; }
    lines.push({ bookId: hit.id, costPaise: b.costPaise, supplierCode: b.code || null });
    console.log(`    book ${b.code || '-'} → ${hit.sku} ${hit.title} (${hit.language}) at ₹${(b.costPaise / 100).toFixed(2)}`);
  }
  if (apply && id && lines.length) await call('POST', '/suppliers/books', { requestId: randomUUID(), supplierId: id, lines });
}
if (unmatched.length) {
  console.log('\nNot found in the catalogue (link these in the app: supplier → Books → Add):');
  for (const u of unmatched) console.log('  - ' + u);
}
console.log(apply ? '\nDone.' : '\nNothing saved (dry run).');
