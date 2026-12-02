import { Pool } from 'pg';
import { randomBytes,scryptSync } from 'node:crypto';
async function run(){const u=process.env.BBT_ADMIN_USERNAME,p=process.env.BBT_ADMIN_PASSWORD;if(!process.env.DATABASE_URL||!u||!p||p.length<12)throw new Error('Database URL, admin username and strong password required');const pool=new Pool({connectionString:process.env.DATABASE_URL});try{const salt=randomBytes(16).toString('hex');const h=salt+':'+scryptSync(p,salt,64).toString('hex');const r=await pool.query("INSERT INTO staff(username,password_hash,role) VALUES($1,$2,'super_admin') ON CONFLICT(username) DO NOTHING RETURNING id",[u,h]);if(!r.rowCount)throw new Error('Username already exists');console.log('Admin created');}finally{await pool.end();}}
run().catch(e=>{console.error(e.message);process.exit(1);});
