// Accounts, locations, catalogue, staff, stock, transfers, shifts and QR codes (moved from main.ts).
import { shiftMembersChanged, transferSent } from './notifications';
import { Body, Controller, Get, Post, Headers, HttpException, BadRequestException, UnauthorizedException, ForbiddenException, ConflictException, ServiceUnavailableException, Query, Param, NotFoundException } from '@nestjs/common';
import { pool, hash, uuid, str, qty, day, password, verify, auth, admin, realAdmin, access, assertLocationAccess, tx, operation, location, move, money, lockedShift, equalCredit, num } from './core';
import type { Actor, PoolClient } from './core';
import { asDay, computeShiftShare } from './shared';
import { razorpayMode } from './checkout';
import { startSession, freeMobile } from './login-otp';
import { STAFF_PROFILE_COLS, parseStaffProfile, upsertStaffProfile, mapStaffRow } from './staff-hr';

/** Roles an admin can give. A super admin account is never made or changed here. */
export const STAFF_ROLES = ['godown_manager', 'stall_manager', 'allocation_manager', 'seller', 'auditor', 'bbt_admin'];
/** Who works for all places at once in the lists: the stall manager who allocates people sees every stall. */
const wide = (a: Actor) => (a.role === 'allocation_manager' ? 'auditor' : a.role);

async function freeCode(c: PoolClient, code: string | null) {
  if (code && (await c.query('SELECT 1 FROM staff WHERE employee_code=$1', [code])).rowCount) throw new ConflictException(`Employee code ${code} is already used`);
}

/** Clear and re-set shift members; for open shifts also refresh rate snapshots. */
/** Today's date in IST as YYYY-MM-DD: allocation for earlier days is history and stays locked. */
function istToday(): string { return new Date(Date.now() + 19800000).toISOString().slice(0, 10); }
const PAST_LOCKED = 'Past dates are locked: allocation can only be changed for today or later';

async function replaceShiftMembers(c: PoolClient, shift: { id: string; status: string; rate_bps?: number | null }, staffIds: string[], by: string) {
  const before = (await c.query('SELECT staff_id FROM shift_members WHERE shift_id=$1', [shift.id])).rows.map(r => r.staff_id);
  const removed = (await c.query('SELECT staff_id FROM shift_members WHERE shift_id=$1 AND NOT (staff_id = ANY($2::uuid[]))', [shift.id, staffIds])).rows.map(r => r.staff_id);
  if (removed.length && (await c.query('SELECT 1 FROM shift_attendance WHERE shift_id=$1 AND staff_id = ANY($2::uuid[])', [shift.id, removed])).rowCount)
    throw new ConflictException('Someone you removed has already opened this shift; they can\'t be taken off it');
  await c.query('DELETE FROM shift_member_rates WHERE shift_id=$1', [shift.id]);
  if (removed.length) await c.query('DELETE FROM shift_members WHERE shift_id=$1 AND staff_id = ANY($2::uuid[])', [shift.id, removed]);
  for (const worker of staffIds) {
    await c.query('INSERT INTO shift_members VALUES($1,$2) ON CONFLICT DO NOTHING', [shift.id, worker]);
  }
  if (shift.status === 'open' && staffIds.length) {
    const fallback = Number(shift.rate_bps ?? 0);
    await c.query(
      `INSERT INTO shift_member_rates(shift_id,staff_id,rate_bps)
       SELECT m.shift_id, m.staff_id, COALESCE(w.incentive_rate_bps, $2)
       FROM shift_members m JOIN staff w ON w.id=m.staff_id WHERE m.shift_id=$1`,
      [shift.id, fallback]
    );
  }
  await shiftMembersChanged(c, by, shift.id, before, staffIds);
}

@Controller()
export class CoreApi {
 /** Uptime check for the server monitor (scripts/healthcheck.sh): database, last migration and payment mode. */
 @Get('health') async health(){try{await pool.query('SELECT 1');const m=(await pool.query('SELECT max(version) AS v FROM schema_migrations').catch(()=>({rows:[{v:null}]}))).rows[0];return {status:'ok',database:'ok',migration:m?.v??null,razorpay:razorpayMode(),environment:process.env.BBT_ENV||'production',time:new Date().toISOString()};}catch{throw new ServiceUnavailableException();}}
 @Post('auth/login') async login(@Body() b:any){const u=str(b.username,100),p=str(b.password,256);const r=(await pool.query('SELECT * FROM staff WHERE lower(username)=lower($1) AND active',[u])).rows[0];if(!r||!verify(p,r.password_hash))throw new UnauthorizedException('Invalid credentials');return startSession(r);}
 @Post('auth/logout') async logout(@Headers('authorization') h:string){await auth(h);const t=hash(h.slice(7));await pool.query('DELETE FROM push_devices WHERE session_hash=$1',[t]);await pool.query('DELETE FROM sessions WHERE token_hash=$1',[t]);return {ok:true};}
 @Get('me') async me(@Headers('authorization') h:string){const a=await auth(h);const r=(await pool.query('SELECT id,username,display_name,role,employee_code FROM staff WHERE id=$1 AND active',[a.id])).rows[0];if(!r)throw new UnauthorizedException();return {id:r.id,username:r.username,displayName:r.display_name||r.username,role:a.role,realRole:r.role,employeeCode:r.employee_code||null};}
 @Get('locations') async locations(@Headers('authorization') h:string){const a=await auth(h);return (await pool.query("SELECT l.* FROM locations l WHERE l.active AND ($2 IN ('super_admin','auditor') OR EXISTS(SELECT 1 FROM staff_locations x WHERE x.location_id=l.id AND x.staff_id=$1)) ORDER BY name",[a.id,wide(a)])).rows;}
 @Post('locations') async addLocation(@Headers('authorization') h:string,@Body() b:any){admin(await auth(h));if(!['godown','stall'].includes(b.kind))throw new BadRequestException();return (await pool.query('INSERT INTO locations(name,kind) VALUES($1,$2) RETURNING *',[str(b.name),b.kind])).rows[0];}
 @Get('books') async books(@Headers('authorization') h:string){await auth(h);return (await pool.query(`SELECT b.id,b.sku,b.isbn,b.title,b.language,b.price_paise AS book_price_paise,b.active,b.edition,b.cover_id,b.max_price_paise,b.offer_item,ARRAY(SELECT code FROM book_barcodes WHERE book_id=b.id) AS barcodes,
      coalesce((SELECT pp.price_paise FROM product_prices pp JOIN price_lists pl ON pl.id=pp.price_list_id
        WHERE pp.book_id=b.id AND pl.name='STANDARD' AND pl.active AND pp.effective_from<=(now() AT TIME ZONE 'Asia/Kolkata')::date ORDER BY pp.effective_from DESC LIMIT 1), b.price_paise) AS effective_price_paise,
      coalesce((SELECT sum(s.quantity) FROM stock s JOIN locations l ON l.id=s.location_id WHERE s.book_id=b.id AND l.kind='godown'),0)::int AS godown_qty,
      coalesce((SELECT sum(s.quantity) FROM stock s JOIN locations l ON l.id=s.location_id WHERE s.book_id=b.id AND l.kind='stall'),0)::int AS stall_qty
      FROM books b WHERE b.active ORDER BY b.title,b.language`)).rows;}
 @Post('books') async addBook(@Headers('authorization') h:string,@Body() b:any){admin(await auth(h));return (await pool.query('INSERT INTO books(sku,isbn,title,language,price_paise) VALUES($1,$2,$3,$4,$5) RETURNING *',[str(b.sku),b.isbn?str(b.isbn):null,str(b.title),str(b.language),qty(b.pricePaise,0)])).rows[0];}
 @Post('books/price') async setBookPrice(@Headers('authorization') h:string,@Body() b:any){const a=await auth(h);admin(a);const bookId=uuid(b.bookId),price=qty(b.pricePaise,1);const istToday=new Date().toLocaleDateString('en-CA',{timeZone:'Asia/Kolkata'});const eff=str(b.effectiveFrom||istToday);if(!/^\d{4}-\d{2}-\d{2}$/.test(eff))throw new BadRequestException('Invalid effective date');return operation(a,b,'bookPrice',async(c,id)=>{if(!(await c.query('SELECT 1 FROM books WHERE id=$1 AND active',[bookId])).rowCount)throw new BadRequestException('Unknown book');await c.query(`INSERT INTO product_prices(price_list_id,book_id,price_paise,effective_from)
      SELECT id,$1,$2,$3 FROM price_lists WHERE name='STANDARD'
      ON CONFLICT (price_list_id,book_id,effective_from) DO UPDATE SET price_paise=EXCLUDED.price_paise`,[bookId,price,eff]);await c.query("UPDATE books SET price_paise=$2 WHERE id=$1 AND $3::date<=(now() AT TIME ZONE 'Asia/Kolkata')::date",[bookId,price,eff]);const row=(await c.query('SELECT id,sku,title,language,price_paise FROM books WHERE id=$1',[bookId])).rows[0];return {id,book:row,pricePaise:price,effectiveFrom:eff};});}
 @Get('reports/unpriced-stall-stock') async unpricedStallStock(@Headers('authorization') h:string){admin(await auth(h));const books=(await pool.query(`SELECT b.id,b.sku,b.title,b.language,
      coalesce((SELECT sum(s.quantity) FROM stock s JOIN locations l ON l.id=s.location_id WHERE s.book_id=b.id AND l.kind='godown'),0)::int AS godown_qty,
      coalesce((SELECT sum(s.quantity) FROM stock s JOIN locations l ON l.id=s.location_id WHERE s.book_id=b.id AND l.kind='stall'),0)::int AS stall_qty
      FROM books b WHERE b.active AND coalesce((SELECT pp.price_paise FROM product_prices pp JOIN price_lists pl ON pl.id=pp.price_list_id
        WHERE pp.book_id=b.id AND pl.name='STANDARD' AND pl.active AND pp.effective_from<=(now() AT TIME ZONE 'Asia/Kolkata')::date ORDER BY pp.effective_from DESC LIMIT 1), b.price_paise)<=0
      AND EXISTS (SELECT 1 FROM stock s JOIN locations l ON l.id=s.location_id WHERE s.book_id=b.id AND l.kind='stall' AND s.quantity>0)
      ORDER BY stall_qty DESC, b.title`)).rows;const stalls=(await pool.query(`SELECT b.sku,l.name AS stall,s.quantity FROM stock s
      JOIN books b ON b.id=s.book_id JOIN locations l ON l.id=s.location_id
      WHERE l.kind='stall' AND s.quantity>0 AND b.active AND coalesce((SELECT pp.price_paise FROM product_prices pp JOIN price_lists pl ON pl.id=pp.price_list_id
        WHERE pp.book_id=b.id AND pl.name='STANDARD' AND pl.active AND pp.effective_from<=(now() AT TIME ZONE 'Asia/Kolkata')::date ORDER BY pp.effective_from DESC LIMIT 1), b.price_paise)<=0
      ORDER BY b.sku,l.name`)).rows;const bySku=new Map<string,Record<string,number>>();for(const r of stalls){if(!bySku.has(r.sku))bySku.set(r.sku,{});bySku.get(r.sku)![r.stall]=r.quantity;}return books.map((b:any)=>({sku:b.sku,title:b.title,language:b.language,godown_qty:b.godown_qty,stall_qty:b.stall_qty,stall_quantities:bySku.get(b.sku)||{},selling_price_rupees:null,book_id:b.id}));}
 @Post('staff') async staff(@Headers('authorization') h:string,@Body() b:any){admin(await auth(h));const p=str(b.password,256);let role=b.role==='staff'?'seller':b.role;if(p.length<8||!STAFF_ROLES.includes(role)||!Array.isArray(b.locationIds)||b.locationIds.length>100)throw new BadRequestException();const rate=b.incentiveRateBps===undefined||b.incentiveRateBps===null||b.incentiveRateBps===''?null:qty(b.incentiveRateBps,0);if(rate!==null&&rate>10000)throw new BadRequestException('Invalid incentive rate');const profile=parseStaffProfile(b);const display=profile.fullName||(b.displayName?str(b.displayName,120):null);const code=b.employeeCode?str(b.employeeCode,40):null;const user=str(b.username,100);return tx(async c=>{if((await c.query('SELECT 1 FROM staff WHERE lower(username)=lower($1)',[user])).rowCount)throw new ConflictException(`Username ${user} is already taken`);await freeCode(c,code);if(profile.mobile)profile.mobile=await freeMobile(c,profile.mobile,null,true);const r=(await c.query('INSERT INTO staff(username,password_hash,role,display_name,employee_code,incentive_rate_bps) VALUES($1,$2,$3,$4,$5,$6) RETURNING id,username,role,display_name,employee_code,incentive_rate_bps',[user,password(p),role,display,code,rate])).rows[0];for(const l of new Set(b.locationIds.map(uuid))){if(!(await c.query("SELECT 1 FROM locations WHERE id=$1 AND active",[l])).rowCount)throw new BadRequestException('Invalid location');await c.query('INSERT INTO staff_locations VALUES($1,$2)',[r.id,l]);}if(!profile.fullName&&display)profile.fullName=display;await upsertStaffProfile(c,r.id,profile);return r;});}
 @Post('staff/update') async staffUpdate(@Headers('authorization') h:string,@Body() b:any){const a=await auth(h);admin(a);const worker=uuid(b.staffId);return operation(a,b,'staffUpdate',async(c,id)=>{const cur=(await c.query("SELECT * FROM staff WHERE id=$1 AND role<>'super_admin'",[worker])).rows[0];if(!cur)throw new BadRequestException('Invalid employee');let role=b.role===undefined?cur.role:(b.role==='staff'?'seller':b.role);if(!STAFF_ROLES.includes(role))throw new BadRequestException('Invalid role');const profile=parseStaffProfile(b);const display=profile.fullName||(b.displayName!==undefined?(b.displayName?str(b.displayName,120):null):cur.display_name);const code=b.employeeCode!==undefined?(b.employeeCode?str(b.employeeCode,40):null):cur.employee_code;const rate=b.incentiveRateBps===undefined?cur.incentive_rate_bps:(b.incentiveRateBps===null||b.incentiveRateBps===''?null:qty(b.incentiveRateBps,0));if(rate!==null&&rate>10000)throw new BadRequestException('Invalid incentive rate');if(code!==cur.employee_code)await freeCode(c,code);if(b.password){const p=str(b.password,256);if(p.length<8)throw new BadRequestException('Password must be 8+ characters');await c.query('UPDATE staff SET password_hash=$2 WHERE id=$1',[worker,password(p)]);await c.query('DELETE FROM push_devices WHERE staff_id=$1',[worker]);}await c.query('UPDATE staff SET role=$2,display_name=$3,employee_code=$4,incentive_rate_bps=$5 WHERE id=$1',[worker,role,display,code,rate]);if(Array.isArray(b.locationIds)){if(b.locationIds.length>100)throw new BadRequestException();const ids=[...new Set<string>(b.locationIds.map(uuid))];await c.query('DELETE FROM staff_locations WHERE staff_id=$1',[worker]);for(const l of ids){if(!(await c.query('SELECT 1 FROM locations WHERE id=$1 AND active',[l])).rowCount)throw new BadRequestException('Invalid location');await c.query('INSERT INTO staff_locations VALUES($1,$2)',[worker,l]);}}if(!profile.fullName&&display)profile.fullName=display;if(profile.mobile)profile.mobile=await freeMobile(c,profile.mobile,worker,true);await upsertStaffProfile(c,worker,profile);return {id,staffId:worker};});}
 @Post('staff/locations') async staffLocations(@Headers('authorization') h:string,@Body() b:any){const a=await auth(h);admin(a);const worker=uuid(b.staffId);if(!Array.isArray(b.locationIds)||b.locationIds.length>100)throw new BadRequestException();const ids=[...new Set<string>(b.locationIds.map(uuid))];return operation(a,b,'staffLocations',async(c,id)=>{const s=(await c.query("SELECT id,role FROM staff WHERE id=$1 AND role<>'super_admin'",[worker])).rows[0];if(!s)throw new BadRequestException('Invalid employee');await c.query('DELETE FROM staff_locations WHERE staff_id=$1',[worker]);for(const l of ids){if(!(await c.query('SELECT 1 FROM locations WHERE id=$1 AND active',[l])).rowCount)throw new BadRequestException('Invalid location');await c.query('INSERT INTO staff_locations VALUES($1,$2)',[worker,l]);}return {id,staffId:worker,locationIds:ids};});}
 @Post('staff/active') async staffActive(@Headers('authorization') h:string,@Body() b:any){const a=await auth(h);admin(a);const worker=uuid(b.staffId);if(typeof b.active!=='boolean')throw new BadRequestException('active required');return operation(a,b,'staffActive',async(c,id)=>{if(worker===a.id)throw new BadRequestException('Cannot deactivate yourself');const r=await c.query("UPDATE staff SET active=$2 WHERE id=$1 AND role<>'super_admin' RETURNING id,username,active",[worker,b.active]);if(!r.rowCount)throw new BadRequestException('Invalid employee');return {id,staff:r.rows[0]};});}
 /** The super admin gives a person all sections, or takes that back; their own role stays on the account. */
 @Post('staff/full-access') async fullAccess(@Headers('authorization') h:string,@Body() b:any){const a=await auth(h);realAdmin(a);const worker=uuid(b.staffId);if(typeof b.fullAccess!=='boolean')throw new BadRequestException('fullAccess required');return operation(a,b,'staffFullAccess',async(c,id)=>{const r=await c.query("UPDATE staff SET full_access=$2 WHERE id=$1 AND role<>'super_admin' RETURNING id",[worker,b.fullAccess]);if(!r.rowCount)throw new BadRequestException('Invalid employee');return {id,staffId:worker,fullAccess:b.fullAccess};});}
 @Post('locations/active') async locationActive(@Headers('authorization') h:string,@Body() b:any){const a=await auth(h);admin(a);const loc=uuid(b.locationId);if(typeof b.active!=='boolean')throw new BadRequestException('active required');return operation(a,b,'locationActive',async(c,id)=>{const r=await c.query('UPDATE locations SET active=$2 WHERE id=$1 RETURNING *',[loc,b.active]);if(!r.rowCount)throw new BadRequestException('Invalid location');return {id,location:r.rows[0]};});}
 @Post('locations/rename') async locationRename(@Headers('authorization') h:string,@Body() b:any){const a=await auth(h);admin(a);const loc=uuid(b.locationId),name=str(b.name);return operation(a,b,'locationRename',async(c,id)=>{const r=await c.query('UPDATE locations SET name=$2 WHERE id=$1 RETURNING *',[loc,name]);if(!r.rowCount)throw new BadRequestException('Invalid location');return {id,location:r.rows[0]};});}
 @Post('books/update') async bookUpdate(@Headers('authorization') h:string,@Body() b:any){const a=await auth(h);admin(a);const bookId=uuid(b.bookId);return operation(a,b,'bookUpdate',async(c,id)=>{const cur=(await c.query('SELECT * FROM books WHERE id=$1',[bookId])).rows[0];if(!cur)throw new BadRequestException('Unknown book');const title=b.title!==undefined?str(b.title):cur.title;const language=b.language!==undefined?str(b.language):cur.language;const sku=b.sku!==undefined?str(b.sku):cur.sku;const isbn=b.isbn===null||b.isbn===''?null:(b.isbn!==undefined?str(b.isbn):cur.isbn);const active=typeof b.active==='boolean'?b.active:cur.active;const r=(await c.query('UPDATE books SET title=$2,language=$3,sku=$4,isbn=$5,active=$6 WHERE id=$1 RETURNING id,sku,isbn,title,language,price_paise,active,edition',[bookId,title,language,sku,isbn,active])).rows[0];return {id,book:r};});}
 @Get('admin/overview') async adminOverview(@Headers('authorization') h:string){if(!['super_admin','auditor'].includes((await auth(h)).role))throw new ForbiddenException();const locs=(await pool.query("SELECT kind,count(*)::int AS n FROM locations WHERE active GROUP BY kind")).rows;const stock=(await pool.query(`SELECT l.kind,COALESCE(SUM(s.quantity),0)::bigint AS qty FROM stock s JOIN locations l ON l.id=s.location_id WHERE l.active GROUP BY l.kind`)).rows;const staff=(await pool.query("SELECT role,count(*)::int AS n FROM staff WHERE active GROUP BY role")).rows;const shifts=(await pool.query("SELECT status,count(*)::int AS n FROM shifts GROUP BY status")).rows;const books=(await pool.query(`SELECT count(*)::int AS total,
      count(*) FILTER (WHERE coalesce((SELECT pp.price_paise FROM product_prices pp JOIN price_lists pl ON pl.id=pp.price_list_id WHERE pp.book_id=b.id AND pl.name='STANDARD' AND pl.active AND pp.effective_from<=(now() AT TIME ZONE 'Asia/Kolkata')::date ORDER BY pp.effective_from DESC LIMIT 1), b.price_paise)<=0)::int AS unpriced
      FROM books b WHERE b.active`)).rows[0];
   const byStall=(await pool.query(`SELECT l.id,l.name,COALESCE(SUM(s.quantity),0)::int AS qty,
      (SELECT count(*)::int FROM staff_locations x JOIN staff w ON w.id=x.staff_id WHERE x.location_id=l.id AND w.active) AS staff_count
      FROM locations l LEFT JOIN stock s ON s.location_id=l.id WHERE l.active AND l.kind='stall' GROUP BY l.id,l.name ORDER BY l.name`)).rows;
   return {locations:Object.fromEntries(locs.map((r:any)=>[r.kind,r.n])),stockUnits:Object.fromEntries(stock.map((r:any)=>[r.kind,num(r.qty)])),staffByRole:Object.fromEntries(staff.map((r:any)=>[r.role,r.n])),shiftsByStatus:Object.fromEntries(shifts.map((r:any)=>[r.status,r.n])),books:{total:num(books.total),unpriced:num(books.unpriced)},stalls:byStall};}
 @Get('stock') async stock(@Headers('authorization') h:string){const a=await auth(h);return (await pool.query(`SELECT s.*,b.title,b.language,b.sku,b.isbn,b.price_paise,b.max_price_paise,b.offer_item,ARRAY(SELECT code FROM book_barcodes WHERE book_id=b.id) AS barcodes,
      coalesce((SELECT pp.price_paise FROM product_prices pp JOIN price_lists pl ON pl.id=pp.price_list_id
        WHERE pp.book_id=b.id AND pl.name='STANDARD' AND pl.active AND pp.effective_from<=(now() AT TIME ZONE 'Asia/Kolkata')::date ORDER BY pp.effective_from DESC LIMIT 1), b.price_paise) AS effective_price_paise
      FROM stock s JOIN books b ON b.id=s.book_id JOIN locations l ON l.id=s.location_id AND l.active
      WHERE $2 IN ('super_admin','auditor') OR EXISTS(SELECT 1 FROM staff_locations x WHERE x.location_id=s.location_id AND x.staff_id=$1)`,[a.id,a.role])).rows;}
 @Post('receipts') async receipt(@Headers('authorization') h:string,@Body() b:any){const a=await auth(h),l=uuid(b.locationId),book=uuid(b.bookId),q=qty(b.quantity);return operation(a,b,'receipt',async(c,id)=>{await access(c,a,l,['godown_manager']);await location(c,l,'godown');await move(c,a,l,book,q,'receipt',id);return {id};});}
 @Post('transfers') async dispatch(@Headers('authorization') h:string,@Body() b:any){const a=await auth(h),s=uuid(b.sourceId),d=uuid(b.destinationId),book=uuid(b.bookId),q=qty(b.quantity);return operation(a,b,'dispatch',async(c,id)=>{await access(c,a,s,['godown_manager']);await location(c,s,'godown');await location(c,d,'stall');await c.query('INSERT INTO transfers(id,source_id,destination_id,created_by) VALUES($1,$2,$3,$4)',[id,s,d,a.id]);await c.query('INSERT INTO transfer_lines(transfer_id,book_id,dispatched) VALUES($1,$2,$3)',[id,book,q]);await move(c,a,s,book,-q,'dispatch',id);await transferSent(c,a.id,id);return {id};});}
 @Get('staff') async listStaff(@Headers('authorization') h:string){const a=await auth(h);if(!['super_admin','stall_manager','auditor','allocation_manager'].includes(a.role))throw new ForbiddenException();
   // The stall manager needs names and phone numbers of the people who can work at a stall, not their papers or pay.
   if(a.role==='allocation_manager')return (await pool.query(`SELECT s.id,s.username,s.display_name,s.employee_code,s.role,s.active,p.full_name,p.mobile,
      ARRAY(SELECT location_id FROM staff_locations WHERE staff_id=s.id) AS location_ids,
      ARRAY(SELECT l.name FROM staff_locations x JOIN locations l ON l.id=x.location_id WHERE x.staff_id=s.id ORDER BY l.name) AS location_names
      FROM staff s LEFT JOIN staff_profiles p ON p.staff_id=s.id WHERE s.active AND s.role IN ('seller','stall_manager')
      ORDER BY COALESCE(p.full_name,s.display_name,s.username)`)).rows;
   const rows=(await pool.query(`SELECT s.id,s.username,s.display_name,s.employee_code,s.role,s.active,s.full_access,
      CASE WHEN $2 IN ('super_admin','auditor') THEN s.incentive_rate_bps ELSE NULL END AS incentive_rate_bps,
      ARRAY(SELECT location_id FROM staff_locations WHERE staff_id=s.id) AS location_ids,
      ARRAY(SELECT l.name FROM staff_locations x JOIN locations l ON l.id=x.location_id WHERE x.staff_id=s.id ORDER BY l.name) AS location_names,
      (SELECT d.id FROM staff_documents d WHERE d.staff_id=s.id AND d.kind='photo' LIMIT 1) AS photo_id,
      ${STAFF_PROFILE_COLS}
      FROM staff s LEFT JOIN staff_profiles p ON p.staff_id=s.id
      WHERE $2 IN ('super_admin','auditor') OR EXISTS(SELECT 1 FROM staff_locations x JOIN staff_locations y ON x.location_id=y.location_id WHERE x.staff_id=$1 AND y.staff_id=s.id)
      ORDER BY COALESCE(p.full_name,s.display_name,s.username)`,[a.id,a.role])).rows;
   return rows.map(mapStaffRow);}
 @Get('shifts') async shifts(@Headers('authorization') h:string){const a=await auth(h);return (await pool.query(`SELECT s.*,l.name AS location_name,
      ARRAY(SELECT staff_id FROM shift_members WHERE shift_id=s.id) AS member_ids,
      ARRAY(SELECT w.username FROM shift_members m JOIN staff w ON w.id=m.staff_id WHERE m.shift_id=s.id ORDER BY w.username) AS member_usernames,
      ARRAY(SELECT COALESCE(p.full_name,w.display_name,w.username) FROM shift_members m JOIN staff w ON w.id=m.staff_id LEFT JOIN staff_profiles p ON p.staff_id=w.id WHERE m.shift_id=s.id ORDER BY COALESCE(p.full_name,w.display_name,w.username)) AS member_names
    FROM shifts s JOIN locations l ON l.id=s.location_id
    WHERE $2 IN ('super_admin','auditor') OR EXISTS(SELECT 1 FROM staff_locations x WHERE x.staff_id=$1 AND x.location_id=s.location_id)
    ORDER BY starts_at DESC LIMIT 500`,[a.id,wide(a)])).rows;}
 @Post('shifts') async schedule(@Headers('authorization') h:string,@Body() b:any){const a=await auth(h),l=uuid(b.locationId);const start=str(b.startsAt),end=str(b.endsAt),day=str(b.businessDate);if(!/^\d{4}-\d{2}-\d{2}$/.test(day)||!Number.isFinite(Date.parse(start))||!Number.isFinite(Date.parse(end))||Date.parse(end)<=Date.parse(start)||!/(Z|[+-]\d\d:\d\d)$/.test(start)||!/(Z|[+-]\d\d:\d\d)$/.test(end))throw new BadRequestException('Invalid shift times');return operation(a,b,'schedule',async(c,id)=>{await access(c,a,l,['stall_manager','allocation_manager']);await location(c,l,'stall');await c.query('SELECT id FROM locations WHERE id=$1 FOR UPDATE',[l]);if((await c.query('SELECT 1 FROM daily_closings WHERE location_id=$1 AND business_date=$2',[l,day])).rowCount)throw new ConflictException('Day closed');if((await c.query("SELECT 1 FROM shifts WHERE location_id=$1 AND status<>'cancelled' AND starts_at<$3 AND ends_at>$2",[l,start,end])).rowCount)throw new ConflictException('Overlapping shift');await c.query('INSERT INTO shifts(id,location_id,business_date,starts_at,ends_at) VALUES($1,$2,$3,$4,$5)',[id,l,day,start,end]);return {id};});}
 /** Replace shift members; allowed on scheduled and open shifts for emergency reassignment. */
 @Post('shifts/members') async members(@Headers('authorization') h:string,@Body() b:any){const a=await auth(h),sid=uuid(b.shiftId);if(!Array.isArray(b.staffIds)||b.staffIds.length>100)throw new BadRequestException();const ids=[...new Set<string>((b.staffIds as any[]).map(uuid))];return operation(a,b,'members',async(c,id)=>{const s=await lockedShift(c,a,sid,['stall_manager','allocation_manager']);if(s.status!=='scheduled'&&s.status!=='open')throw new ConflictException('Membership locked');if((await c.query("SELECT 1 FROM shifts WHERE id=$1 AND business_date<(now() AT TIME ZONE 'Asia/Kolkata')::date",[sid])).rowCount)throw new ConflictException(PAST_LOCKED);await replaceShiftMembers(c,s,ids,a.id);return {id,shiftId:sid,staffIds:ids};});}
 /** One-shot allocate: grant stall ACL, create shift if needed, set members. */
 @Post('shifts/allocate') async allocate(@Headers('authorization') h:string,@Body() b:any){
   const a=await auth(h),l=uuid(b.locationId);
   const start=str(b.startsAt),end=str(b.endsAt),day=str(b.businessDate);
   if(!Array.isArray(b.staffIds)||b.staffIds.length>100)throw new BadRequestException();
   if(!/^\d{4}-\d{2}-\d{2}$/.test(day)||!Number.isFinite(Date.parse(start))||!Number.isFinite(Date.parse(end))||Date.parse(end)<=Date.parse(start)||!/(Z|[+-]\d\d:\d\d)$/.test(start)||!/(Z|[+-]\d\d:\d\d)$/.test(end))throw new BadRequestException('Invalid shift times');
   if(day<istToday())throw new ConflictException(PAST_LOCKED);
   const ids=[...new Set<string>((b.staffIds as any[]).map(uuid))];
   return operation(a,b,'allocate',async(c,id)=>{
     await access(c,a,l,['stall_manager','allocation_manager']);
     await location(c,l,'stall');
     await c.query('SELECT id FROM locations WHERE id=$1 FOR UPDATE',[l]);
     if((await c.query('SELECT 1 FROM daily_closings WHERE location_id=$1 AND business_date=$2',[l,day])).rowCount)throw new ConflictException('Day closed');
     for(const worker of ids){
       const w=(await c.query("SELECT id,role,active FROM staff WHERE id=$1 AND role IN ('seller','stall_manager')",[worker])).rows[0];
       if(!w||!w.active)throw new BadRequestException('Invalid employee');
       await c.query('INSERT INTO staff_locations VALUES($1,$2) ON CONFLICT DO NOTHING',[worker,l]);
     }
     let shift=(await c.query(
       "SELECT * FROM shifts WHERE location_id=$1 AND status IN ('scheduled','open') AND starts_at<$3 AND ends_at>$2 ORDER BY starts_at LIMIT 1 FOR UPDATE",
       [l,start,end]
     )).rows[0];
     if(!shift){
       if(!ids.length)return {id,shiftId:null,locationId:l,businessDate:day,status:null,staffIds:[],memberIds:[],memberNames:[],memberUsernames:[]};
       if((await c.query("SELECT 1 FROM shifts WHERE location_id=$1 AND status<>'cancelled' AND starts_at<$3 AND ends_at>$2",[l,start,end])).rowCount)
         throw new ConflictException('Overlapping shift');
       await c.query('INSERT INTO shifts(id,location_id,business_date,starts_at,ends_at) VALUES($1,$2,$3,$4,$5)',[id,l,day,start,end]);
       shift=(await c.query('SELECT * FROM shifts WHERE id=$1 FOR UPDATE',[id])).rows[0];
     }
     if(shift.status!=='scheduled'&&shift.status!=='open')throw new ConflictException('Membership locked');
     // Prevent same person on another stall in the same time window.
     if(ids.length){
       const clash=(await c.query(
         `SELECT DISTINCT w.username FROM shift_members m
          JOIN shifts s ON s.id=m.shift_id
          JOIN staff w ON w.id=m.staff_id
          WHERE m.staff_id = ANY($1::uuid[]) AND s.id<>$2 AND s.status IN ('scheduled','open')
            AND s.starts_at < $4 AND s.ends_at > $3`,
         [ids,shift.id,start,end]
       )).rows;
       if(clash.length)throw new ConflictException(`Already allocated: ${clash.map((r:any)=>r.username).join(', ')}`);
     }
     await replaceShiftMembers(c,shift,ids,a.id);
     const members=(await c.query(
       `SELECT ARRAY(SELECT staff_id FROM shift_members WHERE shift_id=$1) AS member_ids,
               ARRAY(SELECT COALESCE(p.full_name,w.display_name,w.username) FROM shift_members m JOIN staff w ON w.id=m.staff_id LEFT JOIN staff_profiles p ON p.staff_id=w.id WHERE m.shift_id=$1 ORDER BY COALESCE(p.full_name,w.display_name,w.username)) AS member_names,
               ARRAY(SELECT w.username FROM shift_members m JOIN staff w ON w.id=m.staff_id WHERE m.shift_id=$1 ORDER BY w.username) AS member_usernames`,
       [shift.id]
     )).rows[0];
     return {id,shiftId:shift.id,locationId:l,businessDate:day,status:shift.status,staffIds:ids,memberIds:members.member_ids,memberNames:members.member_names,memberUsernames:members.member_usernames};
   });
 }
 @Post('incentive-rules') async rule(@Headers('authorization') h:string,@Body() b:any){const a=await auth(h);admin(a);const rate=qty(b.rateBps,0);if(rate>10000)throw new BadRequestException();return operation(a,b,'rule',async(c,id)=>{await c.query('INSERT INTO incentive_rules(id,rate_bps,effective_from,created_by) VALUES($1,$2,$3,$4)',[id,rate,str(b.effectiveFrom),a.id]);return {id};});}
 @Post('staff/incentive-rate') async staffRate(@Headers('authorization') h:string,@Body() b:any){const a=await auth(h);admin(a);const worker=uuid(b.staffId),rate=b.rateBps===null?null:qty(b.rateBps,0);if(rate!==null&&rate>10000)throw new BadRequestException('Invalid rate');return operation(a,b,'staffRate',async(c,id)=>{const r=await c.query("UPDATE staff SET incentive_rate_bps=$2 WHERE id=$1 AND role IN ('seller','stall_manager') RETURNING id",[worker,rate]);if(!r.rowCount)throw new BadRequestException('Invalid employee');return {id,staffId:worker,rateBps:rate};});}
 @Post('shifts/open') async open(@Headers('authorization') h:string,@Body() b:any){const a=await auth(h),sid=uuid(b.shiftId);return operation(a,b,'open',async(c,id)=>{const s=await lockedShift(c,a,sid);if(s.status!=='scheduled')throw new ConflictException('Not scheduled');const r=(await c.query('SELECT * FROM incentive_rules WHERE effective_from<=$1 ORDER BY effective_from DESC LIMIT 1',[s.business_date])).rows[0];if(!r)throw new ConflictException('Configure incentive rate first');if((await c.query("SELECT 1 FROM shift_members m JOIN staff w ON w.id=m.staff_id WHERE m.shift_id=$1 AND (NOT w.active OR w.role NOT IN ('seller','stall_manager') OR NOT EXISTS(SELECT 1 FROM staff_locations x WHERE x.staff_id=w.id AND x.location_id=$2))",[sid,s.location_id])).rowCount)throw new ConflictException('Invalid worker assignment');await c.query("INSERT INTO shift_member_rates(shift_id,staff_id,rate_bps) SELECT m.shift_id,m.staff_id,COALESCE(w.incentive_rate_bps,$2) FROM shift_members m JOIN staff w ON w.id=m.staff_id WHERE m.shift_id=$1",[sid,r.rate_bps]);await c.query("UPDATE shifts SET status='open',incentive_rule_id=$2,rate_bps=$3 WHERE id=$1",[sid,r.id,r.rate_bps]);return {id,shiftId:sid};});}
 @Get('payment-qr-codes') async qrList(@Headers('authorization') h:string){const a=await auth(h);return (await pool.query("SELECT * FROM payment_qr_codes q WHERE $2 IN ('super_admin','auditor') OR EXISTS(SELECT 1 FROM staff_locations x WHERE x.staff_id=$1 AND x.location_id=q.location_id)",[a.id,a.role])).rows;}
 @Post('payment-qr-codes') async qrAdd(@Headers('authorization') h:string,@Body() b:any){const a=await auth(h);admin(a);return operation(a,b,'qr',async(c,id)=>{const l=b.locationId?uuid(b.locationId):null;if(l)await location(c,l,'stall');await c.query('INSERT INTO payment_qr_codes(id,qr_identifier,location_id,purpose,upi_id) VALUES($1,$2,$3,$4,$5)',[id,str(b.qrIdentifier),l,str(b.purpose),b.upiId?str(b.upiId):null]);return {id};});}
}
