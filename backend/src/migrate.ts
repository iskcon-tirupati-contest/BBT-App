import { Pool } from 'pg';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
async function run() {
 if (!process.env.DATABASE_URL) throw new Error('DATABASE_URL required');
 const pool = new Pool({connectionString:process.env.DATABASE_URL});
 try {
 const c=await pool.connect();
 try {
 await c.query('BEGIN');
 await c.query('SELECT pg_advisory_xact_lock(823410)');
 await c.query('CREATE TABLE IF NOT EXISTS schema_migrations (version text PRIMARY KEY, applied_at timestamptz NOT NULL DEFAULT now())');
 const version='001_initial';
 if (!(await c.query('SELECT version FROM schema_migrations WHERE version=$1',[version])).rowCount) {
 await c.query(readFileSync(join(__dirname,'../migrations/001_initial.sql'),'utf8'));
 await c.query('INSERT INTO schema_migrations(version) VALUES($1)',[version]);
 }
 await c.query('COMMIT');
 } catch(e) {await c.query('ROLLBACK');throw e;} finally {c.release();}
 } finally {await pool.end();}
}
run().catch(e=>{console.error(e.message);process.exit(1);});
