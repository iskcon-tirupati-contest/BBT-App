// Shared HTTP/DB helpers for the API test files.
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import pg from 'pg';

export const API = process.env.API_URL;
export const db = new pg.Pool({ connectionString: process.env.DATABASE_URL });
export const rid = () => randomUUID();
export const istDay = (offsetDays = 0) => new Date(Date.now() + 5.5 * 3600e3 + offsetDays * 864e5).toISOString().slice(0, 10);

export async function call(method, path, { token, body } = {}) {
  const res = await fetch(API + path, {
    method,
    headers: { 'content-type': 'application/json', ...(token ? { authorization: `Bearer ${token}` } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  let json; try { json = JSON.parse(text); } catch { json = text; }
  return { status: res.status, json };
}
export const get = (path, token) => call('GET', path, { token });
export const post = (path, body, token) => call('POST', path, { body, token });
export async function ok(p) {
  const r = await p;
  assert.ok(r.status < 300, `expected 2xx, got ${r.status}: ${JSON.stringify(r.json)}`);
  return r.json;
}
export async function status(p, expected) {
  const r = await p;
  assert.equal(r.status, expected, `expected ${expected}, got ${r.status}: ${JSON.stringify(r.json)}`);
  return r.json;
}
export const login = async (username, password) => (await ok(post('/auth/login', { username, password }))).token;
export const adminLogin = () => login('test_admin', 'TestAdminPass123!');
export async function qtyAt(locationId, bookId) {
  return (await db.query('SELECT quantity FROM stock WHERE location_id=$1 AND book_id=$2', [locationId, bookId])).rows[0]?.quantity ?? 0;
}
export async function assertLedgerInvariant() {
  const { rows } = await db.query(`SELECT s.location_id,s.book_id,s.quantity,COALESCE(SUM(m.delta),0)::int AS ledger
    FROM stock s LEFT JOIN inventory_movements m USING(location_id,book_id) GROUP BY 1,2,3`);
  for (const r of rows) assert.equal(r.quantity, r.ledger, `ledger mismatch at ${r.location_id}/${r.book_id}`);
}
