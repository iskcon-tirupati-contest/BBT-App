// Go-live reset: run ONCE on launch day, after testing in the live app is finished.
//
//   Clears every transaction from the testing period: sales, payments, returns, Razorpay orders, shifts, attendance,
//   cash closings, incentive credits, payslips, stock movements, challans, receipts, adjustments, counts, idempotency
//   records and app error reports. Attendance photos of those shifts are deleted from PHOTO_DIR.
//   Removes the test data created by scripts/seed-test-data.mjs (test godown/stalls, TST- books, t_ accounts).
//   Keeps the real setup: staff and their profiles/pay, real locations, books, prices, barcodes, UPI QR codes,
//   shift templates, payroll and incentive settings, and the CURRENT STOCK of real locations, which becomes the
//   opening balance (one 'adjustment' movement per row, so the ledger still matches stock).
//
//   usage:  node dist/golive-reset.js            dry run: prints what would happen, changes nothing
//           node dist/golive-reset.js --confirm=GO-LIVE
//   Take a backup first (scripts/backup.sh). Needs a database role allowed to TRUNCATE (the one migrations use).
import { Pool, type PoolClient } from 'pg';
import { existsSync, unlinkSync } from 'node:fs';
import { join } from 'node:path';
import { DOC_DIR } from './staff-self';

/** Test data is recognised by name (seed script + anything testers add the same way). The dry run lists every match. */
export const TEST_LOCATION = '^(Test |TEST (STALL|GODOWN) RZP|P10 Phone Test$|P15 UI Test$)';      // Test Godown, Test Stall A/B/C, Test Stall D…
export const TEST_USER = '^(t_|p10_|p15_)';             // t_seller1, t_extra1…
export const TEST_SKU = '^TST-[0-9]+$';     // TST-001…

/** Everything that is history, not setup. Nothing in the setup tables references these. */
const HISTORY = [
  'sale_return_lines', 'sale_returns', 'sale_payments', 'sale_offer_lines', 'sale_lines', 'razorpay_orders', 'sales',
  'incentive_allocations', 'shift_closings', 'shift_extensions', 'shift_attendance', 'shift_member_rates', 'shift_members', 'shifts',
  'daily_closings', 'payslips', 'payroll_runs',
  'stock_tickets', 'restocks', 'inventory_movements', 'transfer_lines', 'transfers', 'goods_receipt_lines', 'goods_receipts',
  'stock_adjustment_lines', 'stock_adjustments', 'stock_count_lines', 'stock_counts',
  'operation_requests', 'client_errors', 'login_codes', 'notifications',
  // Purchasing history (suppliers and their book lists are setup and stay).
  'bank_payouts', 'supplier_payments', 'purchase_bill_lines', 'purchase_bills', 'purchase_order_lines', 'purchase_orders',
];

async function count(c: PoolClient, sql: string, params: any[] = []): Promise<number> {
  return Number((await c.query(sql, params)).rows[0].n);
}

export async function goLiveReset(databaseUrl: string, confirm: boolean, photoDir?: string, log: (s: string) => void = console.log, docDir?: string) {
  const pool = new Pool({ connectionString: databaseUrl });
  const c = await pool.connect();
  try {
    await c.query('BEGIN');
    const testLocs = (await c.query('SELECT id, name FROM locations WHERE name ~ $1 ORDER BY name', [TEST_LOCATION])).rows;
    const testBooks = (await c.query('SELECT id FROM books WHERE sku ~ $1', [TEST_SKU])).rows.map(r => r.id);
    const testStaff = (await c.query("SELECT id, username FROM staff WHERE username ~ $1 AND role <> 'super_admin' ORDER BY username", [TEST_USER])).rows;
    const locIds = testLocs.map(r => r.id), staffIds = testStaff.map(r => r.id);

    log('History to clear:');
    for (const t of HISTORY) log(`  ${t.padEnd(24)} ${await count(c, `SELECT count(*) AS n FROM ${t}`)}`);
    log(`Test places to remove (${testLocs.length}): ${testLocs.map(r => r.name).join(', ') || '-'}`);
    log(`Test books to remove: ${testBooks.length} (SKU TST-…)`);
    log(`Test accounts to remove (${testStaff.length}): ${testStaff.map(r => r.username).join(', ') || '-'}`);
    log('Check these lists: anything real in them must be renamed before the real run.');
    const opening = (await c.query('SELECT count(*) AS n, COALESCE(sum(quantity),0) AS q FROM stock WHERE quantity > 0 AND NOT (location_id = ANY($1)) AND NOT (book_id = ANY($2))', [locIds, testBooks])).rows[0];
    log(`Opening stock kept: ${opening.n} rows, ${opening.q} units at real locations`);

    if (!confirm) {
      await c.query('ROLLBACK');
      log('\nDry run only. Nothing changed. Re-run with --confirm=GO-LIVE after taking a backup.');
      return { done: false };
    }

    const photos = (await c.query('SELECT checkin_photo AS p FROM shift_attendance WHERE checkin_photo IS NOT NULL UNION SELECT checkout_photo FROM shift_attendance WHERE checkout_photo IS NOT NULL')).rows.map(r => r.p);
    await c.query(`TRUNCATE ${HISTORY.join(', ')} RESTART IDENTITY`);

    // Test data (its history is already gone).
    if (testBooks.length) {
      for (const t of ['stock', 'product_prices', 'product_barcodes', 'product_aliases', 'book_barcodes']) await c.query(`DELETE FROM ${t} WHERE book_id = ANY($1)`, [testBooks]);
      await c.query('DELETE FROM books WHERE id = ANY($1)', [testBooks]);
    }
    if (locIds.length) {
      for (const t of ['stock', 'payment_qr_codes', 'staff_locations', 'shift_templates']) await c.query(`DELETE FROM ${t} WHERE location_id = ANY($1)`, [locIds]);
      await c.query('DELETE FROM locations WHERE id = ANY($1)', [locIds]);
    }
    const testDocs: string[] = (await c.query('SELECT id FROM staff_documents WHERE staff_id = ANY($1)', [staffIds])).rows.map(r => r.id);
    await c.query('DELETE FROM staff_documents WHERE staff_id = ANY($1)', [staffIds]);
    for (const s of testStaff) {
      await c.query('SAVEPOINT s');
      try {
        for (const t of ['sessions', 'staff_locations', 'staff_profiles']) await c.query(`DELETE FROM ${t} WHERE staff_id = $1`, [s.id]);
        await c.query('DELETE FROM staff WHERE id = $1', [s.id]);
        await c.query('RELEASE SAVEPOINT s');
      } catch {
        // Still referenced by some setup row (e.g. created a price): keep it, but switched off and renamed.
        await c.query('ROLLBACK TO SAVEPOINT s');
        await c.query("UPDATE staff SET active = false, username = username || '_removed_' || substr(md5(random()::text), 1, 6) WHERE id = $1", [s.id]);
        await c.query('DELETE FROM sessions WHERE staff_id = $1', [s.id]);
        await c.query('UPDATE staff_profiles SET mobile = NULL WHERE staff_id = $1', [s.id]); // free for the real person
      }
    }

    // Opening balance: the stock that is there now, so the ledger matches stock from day one.
    const admin = (await c.query("SELECT id FROM staff WHERE role = 'super_admin' ORDER BY id LIMIT 1")).rows[0];
    if (!admin) throw new Error('No super admin found');
    await c.query(
      `INSERT INTO inventory_movements(location_id, book_id, delta, kind, reference_id, actor_id)
       SELECT location_id, book_id, quantity, 'adjustment', gen_random_uuid(), $1 FROM stock WHERE quantity > 0`, [admin.id]);
    await c.query('DELETE FROM stock WHERE quantity = 0');
    await c.query('COMMIT');

    let removed = 0;
    if (photoDir) for (const p of photos) {
      const f = join(photoDir, p + '.jpg');
      if (existsSync(f)) { unlinkSync(f); removed++; }
    }
    if (docDir) for (const d of testDocs) { const f = join(docDir, d); if (existsSync(f)) unlinkSync(f); }
    log(`\nDone. History cleared, test data removed, opening stock recorded. ${removed} shift photos deleted.`);
    if (testDocs.length) log(docDir ? `${testDocs.length} documents of test accounts deleted.` : `Documents folder not given: ${testDocs.length} files of test accounts are still on disk.`);
    log('Next: everyone logs in again if needed; allocate the first real shifts.');
    return { done: true, photosRemoved: removed };
  } catch (e) {
    await c.query('ROLLBACK').catch(() => undefined);
    throw e;
  } finally {
    c.release();
    await pool.end();
  }
}

if (require.main === module) {
  const url = process.env.DATABASE_URL;
  if (!url) { console.error('DATABASE_URL required'); process.exit(1); }
  const confirm = process.argv.includes('--confirm=GO-LIVE');
  goLiveReset(url, confirm, process.env.PHOTO_DIR, undefined, DOC_DIR).then(() => process.exit(0)).catch(e => { console.error('Reset failed, nothing changed:', e.message); process.exit(1); });
}
