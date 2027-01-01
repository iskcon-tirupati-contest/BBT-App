import { HttpException, BadRequestException, UnauthorizedException, ForbiddenException, ConflictException } from '@nestjs/common';
import { Pool, PoolClient } from 'pg';
import { randomBytes, scryptSync, timingSafeEqual, createHash } from 'node:crypto';
export type { PoolClient };
export const pool=new Pool({connectionString:process.env.DATABASE_URL,connectionTimeoutMillis:3000});
export const hash=(s:string)=>createHash('sha256').update(s).digest('hex');
export const uuid=(v:any):string=>{if(typeof v!=='string'||!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(v))throw new BadRequestException('Invalid UUID');return v;};
export const str=(v:any,max=200):string=>{if(typeof v!=='string'||!v.trim()||v.length>max)throw new BadRequestException('Invalid text');return v.trim();};
export const qty=(v:any,min=1):number=>{if(!Number.isInteger(v)||v<min||v>1000000)throw new BadRequestException('Invalid quantity or price');return v;};
/** A book price in paise, up to ₹1,00,000 (a full Bhagavatam set costs more than ₹10,000). */
export const price=(v:any,min=1):number=>{if(!Number.isInteger(v)||v<min||v>10000000)throw new BadRequestException('Invalid price');return v;};
export const day=(v:any):string=>{const s=str(v,10);if(!/^\d{4}-\d{2}-\d{2}$/.test(s))throw new BadRequestException('Invalid date');return s;};
export const password=(p:string)=>{const salt=randomBytes(16).toString('hex');return salt+':'+scryptSync(p,salt,64).toString('hex');};
export function verify(p:string,h:string){const [salt,key]=h.split(':');if(!salt||!key||key.length!==128)return false;return timingSafeEqual(scryptSync(p,salt,64),Buffer.from(key,'hex'));}
/** role = what the person may do now; realRole = the role on their account (differs only with full access). */
export type Actor={id:string,role:string,realRole?:string};
export async function auth(header:string):Promise<Actor>{if(!header?.startsWith('Bearer '))throw new UnauthorizedException();const r=await pool.query(`SELECT s.id,CASE WHEN s.full_access THEN 'super_admin' ELSE s.role END AS role,s.role AS "realRole" FROM sessions t JOIN staff s ON s.id=t.staff_id WHERE t.token_hash=$1 AND t.expires_at>now() AND s.active`,[hash(header.slice(7))]);if(!r.rowCount)throw new UnauthorizedException();return r.rows[0];}
/** The owner's accounts only: a person with full access is not enough. */
export function realAdmin(a:Actor){if(a.role!=='super_admin'||(a.realRole??a.role)!=='super_admin')throw new ForbiddenException('Only the super admin can do this');}
export function admin(a:Actor){if(a.role!=='super_admin')throw new ForbiddenException();}
export async function access(c:PoolClient,a:Actor,l:string,roles:string[]){if(a.role==='super_admin')return;if(a.role==='allocation_manager'&&roles.includes(a.role))return;if(!roles.includes(a.role)||!(await c.query('SELECT 1 FROM staff_locations WHERE staff_id=$1 AND location_id=$2',[a.id,l])).rowCount)throw new ForbiddenException();}
export async function assertLocationAccess(a:Actor,l:string){if(a.role==='super_admin'||a.role==='auditor')return;if(!(await pool.query('SELECT 1 FROM staff_locations WHERE staff_id=$1 AND location_id=$2',[a.id,l])).rowCount)throw new ForbiddenException();}
export async function tx<T>(f:(c:PoolClient)=>Promise<T>):Promise<T>{const c=await pool.connect();try{await c.query('BEGIN');const r=await f(c);await c.query('COMMIT');return r;}catch(e:any){await c.query('ROLLBACK');if(e instanceof HttpException)throw e;if(['23505','23503','23514','22003','40P01','40001','P0001'].includes(e.code))throw new ConflictException('Database conflict; verify request and retry');throw e;}finally{c.release();}}
export async function operation(a:Actor,b:any,name:string,f:(c:PoolClient,id:string)=>Promise<any>){const id=uuid(b.requestId);const digest=hash(JSON.stringify(b));return tx(async c=>{await c.query('SELECT pg_advisory_xact_lock(hashtextextended($1,0))',[id]);const old=(await c.query('SELECT * FROM operation_requests WHERE id=$1',[id])).rows[0];if(old){if(old.actor_id!==a.id||old.operation!==name||old.payload_hash!==digest)throw new ConflictException('Request ID reused');return old.response;}const response=await f(c,id);await c.query('INSERT INTO operation_requests(id,actor_id,operation,payload_hash,response) VALUES($1,$2,$3,$4,$5)',[id,a.id,name,digest,JSON.stringify(response)]);return response;});}
export async function location(c:PoolClient,id:string,kind:string){if(!(await c.query('SELECT 1 FROM locations WHERE id=$1 AND kind=$2 AND active',[id,kind])).rowCount)throw new BadRequestException('Invalid location');}
export async function move(c:PoolClient,a:Actor,l:string,b:string,d:number,k:string,ref:string){if(d>0)await c.query('INSERT INTO stock(location_id,book_id,quantity) VALUES($1,$2,$3) ON CONFLICT(location_id,book_id) DO UPDATE SET quantity=stock.quantity+EXCLUDED.quantity',[l,b,d]);else if(!(await c.query('UPDATE stock SET quantity=quantity+$3::integer WHERE location_id=$1 AND book_id=$2 AND quantity>=-($3::integer)',[l,b,d])).rowCount)throw new ConflictException('Insufficient stock');await c.query('INSERT INTO inventory_movements(location_id,book_id,delta,kind,reference_id,actor_id) VALUES($1,$2,$3,$4,$5,$6)',[l,b,d,k,ref,a.id]);}
export function money(v:any):number{if(!Number.isSafeInteger(v)||v<0)throw new BadRequestException('Invalid amount in paise');return v;}
export async function lockedShift(c:PoolClient,a:Actor,id:string,roles=['stall_manager']){const s=(await c.query('SELECT * FROM shifts WHERE id=$1 FOR UPDATE',[id])).rows[0];if(!s)throw new BadRequestException('Unknown shift');await access(c,a,s.location_id,roles);return s;}
export function equalCredit(total:bigint,n:bigint,index:number):bigint{if(n<=0n)return 0n;const i=BigInt(index);return total/n+(i<total%n?1n:0n);}
export function num(v:any):number{const n=Number(v||0);return Number.isFinite(n)?n:0;}
