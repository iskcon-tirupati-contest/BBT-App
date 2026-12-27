// Restock and tickets.
//   A stall shift closes  -> the stall gets a pending restock listing what was sold (from the stock ledger).
//   Admin edits and packs -> a normal godown -> stall challan.
//   The seller checks it  -> all correct: received; missing or damaged: the good books are received and a ticket opens.
//   Admin resolves        -> missing books go back to the godown, to the stall, or are written off. Damaged stay written off.
import { Body, Controller, Get, Post, Headers, BadRequestException, ConflictException, ForbiddenException, NotFoundException } from '@nestjs/common';
import { pool, uuid, str, qty, auth, admin, access, location, operation, move, num } from './core';
import type { PoolClient } from './core';
import { ticketResolved, transferDone, transferSent } from './notifications';

/** Net copies that left the stall by selling: sales (with free items), minus voids and returned books. */
const SOLD_KINDS = "('sale','sale_void','sale_return')";

const optText = (v: any): string | null => (v === undefined || v === null || v === '' ? null : str(v, 2000));

/** Called when a stall shift closes: start the stall's restock, or add this shift to the one still waiting. */
export async function recordRestock(c: PoolClient, shiftId: string) {
  const s = (await c.query('SELECT location_id, business_date::text AS day, opened_at::text AS opened FROM shifts WHERE id=$1', [shiftId])).rows[0];
  const upto = (await c.query('SELECT COALESCE(max(id),0) AS id FROM inventory_movements WHERE location_id=$1', [s.location_id])).rows[0].id;
  const more = await c.query("UPDATE restocks SET upto_movement_id=$2, business_date=$3, updated_at=now() WHERE location_id=$1 AND status='pending'", [s.location_id, upto, s.day]);
  if (more.rowCount) return;
  const last = (await c.query('SELECT max(upto_movement_id) AS id FROM restocks WHERE location_id=$1', [s.location_id])).rows[0].id;
  const from = last ?? (await c.query('SELECT COALESCE(max(id),0) AS id FROM inventory_movements WHERE location_id=$1 AND created_at < COALESCE($2::timestamptz, now())', [s.location_id, s.opened])).rows[0].id;
  // Nothing sold: nothing to pack.
  await c.query(
    `INSERT INTO restocks(location_id,business_date,from_movement_id,upto_movement_id)
     SELECT $1::uuid,$2::date,$3::bigint,$4::bigint WHERE EXISTS(SELECT 1 FROM inventory_movements WHERE location_id=$1::uuid AND id>$3::bigint AND id<=$4::bigint AND kind IN ${SOLD_KINDS}
       GROUP BY book_id HAVING sum(delta)<0)`, [s.location_id, s.day, from, upto]);
}

@Controller()
export class RestockApi {
  /** Admin board: stalls waiting to be packed, packed lately, and tickets (open first). */
  @Get('restocks') async board(@Headers('authorization') h: string) {
    const a = await auth(h);
    if (!['super_admin', 'auditor'].includes(a.role)) throw new ForbiddenException();
    const pending = (await pool.query(
      `SELECT r.id, r.location_id AS "locationId", l.name AS "locationName", r.business_date::text AS "businessDate", r.upto_movement_id AS revision, r.updated_at AS "updatedAt",
          NOT EXISTS(SELECT 1 FROM shifts s WHERE s.location_id=r.location_id AND s.business_date=r.business_date
            AND (s.status='open' OR (s.status='scheduled' AND s.ends_at>now()))) AS "stallClosed",
          COALESCE((SELECT json_agg(x ORDER BY x.title) FROM (
            SELECT b.id AS "bookId", b.title, b.language, b.sku, -sum(m.delta)::int AS sold
              FROM inventory_movements m JOIN books b ON b.id=m.book_id
             WHERE m.location_id=r.location_id AND m.id>r.from_movement_id AND m.id<=r.upto_movement_id AND m.kind IN ${SOLD_KINDS}
             GROUP BY b.id HAVING sum(m.delta)<0) x),'[]') AS lines
        FROM restocks r JOIN locations l ON l.id=r.location_id WHERE r.status='pending' ORDER BY r.business_date, l.name`)).rows;
    const packed = (await pool.query(
      `SELECT r.id, l.name AS "locationName", r.business_date::text AS "businessDate", r.finished_at AS "packedAt", t.challan_no AS "challanNo",
          (SELECT sum(dispatched)::int FROM transfer_lines x WHERE x.transfer_id=t.id) AS units,
          CASE WHEN k.status='open' THEN 'ticket' WHEN t.closed_at IS NULL THEN 'waiting' ELSE 'checked' END AS status
        FROM restocks r JOIN locations l ON l.id=r.location_id JOIN transfers t ON t.id=r.transfer_id LEFT JOIN stock_tickets k ON k.transfer_id=t.id
       ORDER BY r.finished_at DESC LIMIT 30`)).rows;
    const tickets = (await pool.query(
      `SELECT k.id, k.transfer_id AS "transferId", l.name AS "locationName", t.challan_no AS "challanNo", k.note, k.created_at AS "createdAt", k.status, k.resolution,
          k.resolve_note AS "resolveNote", k.resolved_at AS "resolvedAt", COALESCE(p.full_name,w.display_name,w.username) AS "raisedBy",
          (SELECT json_agg(json_build_object('bookId',b.id,'title',b.title,'language',b.language,'missing',x.missing,'damaged',x.damaged) ORDER BY b.title)
             FROM transfer_lines x JOIN books b ON b.id=x.book_id WHERE x.transfer_id=t.id AND x.missing+x.damaged>0) AS lines
        FROM stock_tickets k JOIN transfers t ON t.id=k.transfer_id JOIN locations l ON l.id=k.location_id JOIN staff w ON w.id=k.raised_by
        LEFT JOIN staff_profiles p ON p.staff_id=w.id
       ORDER BY (k.status='open') DESC, k.created_at DESC LIMIT 100`)).rows;
    return {
      pending: pending.map(r => ({ ...r, revision: num(r.revision) })),
      packed: packed.map(r => ({ ...r, challanNo: num(r.challanNo) })),
      tickets: tickets.map(r => ({ ...r, challanNo: num(r.challanNo) })),
    };
  }

  /** Pack: the admin's final list leaves the godown on a challan. Refused if the stall sold more since the list was opened. */
  @Post('restocks/pack') async pack(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    admin(a);
    const rid = uuid(b.restockId), src = uuid(b.sourceId), revision = Number(b.revision);
    if (!Array.isArray(b.lines) || !b.lines.length || b.lines.length > 500) throw new BadRequestException('Add at least one book');
    const lines = b.lines.map((x: any) => ({ book: uuid(x?.bookId), q: qty(x?.quantity) })).sort((x: any, y: any) => x.book.localeCompare(y.book));
    if (new Set(lines.map((l: any) => l.book)).size !== lines.length) throw new BadRequestException('Duplicate book in lines');
    return operation(a, b, 'restockPack', async (c, id) => {
      const r = (await c.query('SELECT * FROM restocks WHERE id=$1 FOR UPDATE', [rid])).rows[0];
      if (!r) throw new NotFoundException('Unknown restock');
      if (r.status !== 'pending') throw new ConflictException('This stall is already packed');
      if (num(r.upto_movement_id) !== revision) throw new ConflictException('This stall sold more books since you opened the list. Open it again.');
      await location(c, src, 'godown');
      await location(c, r.location_id, 'stall');
      const known = (await c.query('SELECT count(*)::int AS n FROM books WHERE id = ANY($1::uuid[]) AND active', [lines.map((l: any) => l.book)])).rows[0].n;
      if (known !== lines.length) throw new BadRequestException('Unknown or inactive book');
      const t = (await c.query("INSERT INTO transfers(id,source_id,destination_id,created_by,kind,notes) VALUES($1,$2,$3,$4,'dispatch','Restock') RETURNING challan_no", [id, src, r.location_id, a.id])).rows[0];
      for (const l of lines) {
        await c.query('INSERT INTO transfer_lines(transfer_id,book_id,dispatched) VALUES($1,$2,$3)', [id, l.book, l.q]);
        await move(c, a, src, l.book, -l.q, 'dispatch', id);
      }
      await c.query("UPDATE restocks SET status='packed', transfer_id=$2, finished_by=$3, finished_at=now(), updated_at=now() WHERE id=$1", [rid, id, a.id]);
      await transferSent(c, a.id, id);
      return { id, restockId: rid, challanNo: num(t.challan_no), units: lines.reduce((n: number, l: any) => n + l.q, 0) };
    });
  }

  /** The stall needs nothing for the next day. */
  @Post('restocks/skip') async skip(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    admin(a);
    const rid = uuid(b.restockId), revision = Number(b.revision);
    return operation(a, b, 'restockSkip', async (c, id) => {
      const r = await c.query("UPDATE restocks SET status='skipped', finished_by=$2, finished_at=now(), updated_at=now() WHERE id=$1 AND status='pending' AND upto_movement_id=$3", [rid, a.id, revision]);
      if (!r.rowCount) throw new ConflictException('This list changed. Open it again.');
      return { id, restockId: rid };
    });
  }

  /**
   * The receiver checks a challan: every pending book, with how many are missing or damaged.
   * Good copies go into stock and the challan closes. Any problem opens a ticket for the admin.
   */
  @Post('transfers/check') async check(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const tid = uuid(b.transferId), note = optText(b.note);
    if (!Array.isArray(b.lines)) throw new BadRequestException('lines required');
    const said = new Map<string, { missing: number; damaged: number }>();
    for (const x of b.lines) said.set(uuid(x?.bookId), { missing: qty(x?.missing ?? 0, 0), damaged: qty(x?.damaged ?? 0, 0) });
    return operation(a, b, 'transferCheck', async (c, id) => {
      const t = (await c.query('SELECT t.*, l.kind AS dest_kind FROM transfers t JOIN locations l ON l.id=t.destination_id WHERE t.id=$1 FOR UPDATE OF t', [tid])).rows[0];
      if (!t) throw new NotFoundException('Unknown transfer');
      if (t.closed_at) throw new ConflictException('This challan is already checked');
      await access(c, a, t.destination_id, t.dest_kind === 'godown' ? ['godown_manager'] : ['stall_manager', 'seller']);
      const pending = (await c.query(`SELECT book_id, dispatched-received-restored AS qty FROM transfer_lines
        WHERE transfer_id=$1 AND received+restored<dispatched ORDER BY book_id FOR UPDATE`, [tid])).rows;
      if (pending.length !== said.size || pending.some(p => !said.has(p.book_id))) throw new ConflictException('This challan changed. Refresh and check again.');
      let received = 0, missing = 0, damaged = 0;
      for (const p of pending) {
        const s = said.get(p.book_id)!, good = p.qty - s.missing - s.damaged;
        if (good < 0) throw new BadRequestException('Missing and damaged are more than what was sent');
        await c.query('UPDATE transfer_lines SET received=received+$3, missing=$4, damaged=$5 WHERE transfer_id=$1 AND book_id=$2', [tid, p.book_id, good, s.missing, s.damaged]);
        if (good) await move(c, a, t.destination_id, p.book_id, good, 'transfer_receipt', id);
        received += good; missing += s.missing; damaged += s.damaged;
      }
      const problem = missing + damaged > 0;
      await c.query('UPDATE transfers SET closed_at=now(), closed_by=$2, close_notes=$3 WHERE id=$1', [tid, a.id, problem ? `Ticket: ${missing} missing, ${damaged} damaged` : null]);
      if (problem) await c.query('INSERT INTO stock_tickets(id,transfer_id,location_id,note,raised_by) VALUES($1,$2,$3,$4,$5)', [id, tid, t.destination_id, note, a.id]);
      await transferDone(c, a.id, tid, missing, damaged);
      return { id, transferId: tid, received, missing, damaged, ticketId: problem ? id : null };
    });
  }

  @Post('stock-tickets/resolve') async resolve(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    admin(a);
    const kid = uuid(b.ticketId), note = optText(b.note), how = b.resolution;
    if (!['godown', 'stall', 'lost'].includes(how)) throw new BadRequestException('resolution must be godown, stall or lost');
    return operation(a, b, 'ticketResolve', async (c, id) => {
      const k = (await c.query('SELECT k.*, t.source_id, t.destination_id FROM stock_tickets k JOIN transfers t ON t.id=k.transfer_id WHERE k.id=$1 FOR UPDATE', [kid])).rows[0];
      if (!k) throw new NotFoundException('Unknown ticket');
      if (k.status !== 'open') throw new ConflictException('Ticket already resolved');
      const lines = (await c.query('SELECT book_id, missing FROM transfer_lines WHERE transfer_id=$1 AND missing>0 ORDER BY book_id FOR UPDATE', [k.transfer_id])).rows;
      if (how !== 'lost') for (const l of lines) {
        await c.query(`UPDATE transfer_lines SET ${how === 'godown' ? 'restored=restored' : 'received=received'}+$3 WHERE transfer_id=$1 AND book_id=$2`, [k.transfer_id, l.book_id, l.missing]);
        await move(c, a, how === 'godown' ? k.source_id : k.destination_id, l.book_id, l.missing, how === 'godown' ? 'transit_restore' : 'transfer_receipt', id);
      }
      await c.query("UPDATE stock_tickets SET status='resolved', resolution=$2, resolve_note=$3, resolved_by=$4, resolved_at=now() WHERE id=$1", [kid, how, note, a.id]);
      await ticketResolved(c, a.id, kid);
      return { id, ticketId: kid, resolution: how };
    });
  }
}
