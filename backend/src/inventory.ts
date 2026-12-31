// Inventory operations: challans (godown→stall, stall→godown returns, stall→stall),
// goods receipts, stock adjustments, physical stock counts and the movement ledger.
// Every stock change goes through move(), so stock always equals the sum of inventory_movements.
import { Body, Controller, Get, Post, Headers, Param, Query, BadRequestException, ConflictException, ForbiddenException, NotFoundException } from '@nestjs/common';
import { pool, uuid, str, qty, auth, admin, access, assertLocationAccess, operation, move, num } from './core';
import type { Actor, PoolClient } from './core';
import { transferDone, transferSent } from './notifications';

type Line = { book: string; q: number };

const MAX_LINES = 500;
const ADJUST_REASONS = ['damaged', 'lost', 'found', 'correction', 'other'];

function optText(v: any, max = 2000): string | null {
  return v === undefined || v === null || v === '' ? null : str(v, max);
}

/** Validates [{bookId, quantity}] and sorts by book id so concurrent requests lock rows in the same order. */
function parseLines(v: any): Line[] {
  if (!Array.isArray(v) || !v.length || v.length > MAX_LINES) throw new BadRequestException(`lines must have 1-${MAX_LINES} entries`);
  const lines = v.map((x: any) => ({ book: uuid(x?.bookId), q: qty(x?.quantity) })).sort((x, y) => x.book.localeCompare(y.book));
  if (new Set(lines.map(l => l.book)).size !== lines.length) throw new BadRequestException('Duplicate book in lines');
  return lines;
}

async function assertBooks(c: PoolClient, books: string[]) {
  const r = await c.query('SELECT count(*)::int AS n FROM books WHERE id = ANY($1::uuid[]) AND active', [books]);
  if (r.rows[0].n !== books.length) throw new BadRequestException('Unknown or inactive book');
}

async function locationKind(c: PoolClient, id: string): Promise<'godown' | 'stall'> {
  const r = (await c.query('SELECT kind FROM locations WHERE id=$1 AND active', [id])).rows[0];
  if (!r) throw new BadRequestException('Invalid location');
  return r.kind;
}

/** Who may receive into / settle a challan at its destination. */
const receiverRoles = (kind: string) => (kind === 'godown' ? ['godown_manager'] : ['stall_manager', 'seller']);
/** Who may count stock at a location (admin always may). */
const counterRoles = (kind: string) => (kind === 'godown' ? ['godown_manager'] : ['stall_manager']);

async function lockTransfer(c: PoolClient, id: string) {
  const t = (await c.query('SELECT t.*, l.kind AS destination_kind FROM transfers t JOIN locations l ON l.id=t.destination_id WHERE t.id=$1 FOR UPDATE OF t', [id])).rows[0];
  if (!t) throw new NotFoundException('Unknown transfer');
  if (t.closed_at) throw new ConflictException('Transfer already closed');
  return t;
}

async function closeIfSettled(c: PoolClient, a: Actor, transferId: string) {
  const r = await c.query(`UPDATE transfers SET closed_at=now(), closed_by=$2
    WHERE id=$1 AND closed_at IS NULL AND NOT EXISTS (SELECT 1 FROM transfer_lines WHERE transfer_id=$1 AND received+restored<dispatched)`, [transferId, a.id]);
  if (r.rowCount) await transferDone(c, a.id, transferId);
}

async function lockOpenCount(c: PoolClient, a: Actor, id: string) {
  const k = (await c.query('SELECT k.*, l.kind AS location_kind FROM stock_counts k JOIN locations l ON l.id=k.location_id WHERE k.id=$1 FOR UPDATE OF k', [id])).rows[0];
  if (!k) throw new NotFoundException('Unknown stock count');
  if (k.status !== 'open') throw new ConflictException('Stock count is not open');
  await access(c, a, k.location_id, counterRoles(k.location_kind));
  return k;
}

const TRANSFER_SCOPE = `($2 IN ('super_admin','auditor') OR EXISTS(SELECT 1 FROM staff_locations x WHERE x.staff_id=$1 AND x.location_id IN (t.source_id,t.destination_id)))`;

@Controller()
export class InventoryApi {
  /** All active locations (names only) so any staff member can pick a transfer destination, e.g. a stall returning to the godown. */
  @Get('locations/directory') async directory(@Headers('authorization') h: string) {
    await auth(h);
    return (await pool.query('SELECT id, name, kind FROM locations WHERE active ORDER BY kind, name')).rows;
  }

  // ---------- Challans ----------

  /** One row per transfer line (shape kept compatible with the Android receive screen). */
  @Get('transfers') async transfers(@Headers('authorization') h: string, @Query() q: any) {
    const a = await auth(h);
    const openOnly = q.open === 'true';
    return (await pool.query(`SELECT t.*, l.book_id, l.dispatched, l.received, l.restored, l.missing, l.damaged, b.title, b.sku, b.language,
        src.name AS source_name, dst.name AS destination_name,
        k.status AS ticket_status, k.note AS ticket_note, k.resolution AS ticket_resolution, k.resolve_note AS ticket_resolve_note
      FROM transfers t JOIN transfer_lines l ON l.transfer_id=t.id JOIN books b ON b.id=l.book_id
      JOIN locations src ON src.id=t.source_id JOIN locations dst ON dst.id=t.destination_id
      LEFT JOIN stock_tickets k ON k.transfer_id=t.id
      WHERE ${TRANSFER_SCOPE} AND ($3::boolean IS FALSE OR t.closed_at IS NULL)
      ORDER BY t.created_at DESC, b.title LIMIT 2000`, [a.id, a.role, openOnly])).rows;
  }

  @Get('transfers/:id') async transfer(@Headers('authorization') h: string, @Param('id') idParam: string) {
    const a = await auth(h);
    const id = uuid(idParam);
    const t = (await pool.query(`SELECT t.*, src.name AS source_name, src.kind AS source_kind, dst.name AS destination_name, dst.kind AS destination_kind,
        w.username AS created_by_username
      FROM transfers t JOIN locations src ON src.id=t.source_id JOIN locations dst ON dst.id=t.destination_id JOIN staff w ON w.id=t.created_by
      WHERE t.id=$3 AND ${TRANSFER_SCOPE}`, [a.id, a.role, id])).rows[0];
    if (!t) throw new NotFoundException();
    const lines = (await pool.query(`SELECT l.book_id AS "bookId", b.title, b.sku, b.language, l.dispatched, l.received, l.restored,
        (l.dispatched-l.received-l.restored) AS pending
      FROM transfer_lines l JOIN books b ON b.id=l.book_id WHERE l.transfer_id=$1 ORDER BY b.title`, [id])).rows;
    return { ...t, challan_no: num(t.challan_no), lines };
  }

  /** Multi-line challan. Route decides the kind: godown→stall dispatch, stall→godown return, stall→stall (admin only). */
  @Post('transfers/batch') async batch(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const src = uuid(b.sourceId), dst = uuid(b.destinationId);
    if (src === dst) throw new BadRequestException('Source and destination must differ');
    const lines = parseLines(b.lines);
    const notes = optText(b.notes);
    return operation(a, b, 'transferBatch', async (c, id) => {
      const sk = await locationKind(c, src), dk = await locationKind(c, dst);
      let kind: string;
      if (sk === 'godown' && dk === 'stall') { kind = 'dispatch'; await access(c, a, src, ['godown_manager']); }
      else if (sk === 'stall' && dk === 'godown') { kind = 'return'; await access(c, a, src, ['stall_manager', 'seller']); }
      else if (sk === 'stall' && dk === 'stall') { kind = 'stall_transfer'; admin(a); }
      else throw new BadRequestException('Unsupported transfer route');
      await assertBooks(c, lines.map(l => l.book));
      const t = (await c.query('INSERT INTO transfers(id,source_id,destination_id,created_by,kind,notes) VALUES($1,$2,$3,$4,$5,$6) RETURNING challan_no',
        [id, src, dst, a.id, kind, notes])).rows[0];
      for (const l of lines) {
        await c.query('INSERT INTO transfer_lines(transfer_id,book_id,dispatched) VALUES($1,$2,$3)', [id, l.book, l.q]);
        await move(c, a, src, l.book, -l.q, 'dispatch', id);
      }
      await transferSent(c, a.id, id);
      return { id, challanNo: num(t.challan_no), kind, lines: lines.map(l => ({ bookId: l.book, quantity: l.q })) };
    });
  }

  /** Receive part or all of one line. Payload/response unchanged from the original endpoint. */
  @Post('transfers/receive') async receive(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const tid = uuid(b.transferId), book = uuid(b.bookId), q = qty(b.quantity);
    return operation(a, b, 'receive', async (c, id) => {
      const t = await lockTransfer(c, tid);
      await access(c, a, t.destination_id, receiverRoles(t.destination_kind));
      const r = await c.query('UPDATE transfer_lines SET received=received+$3 WHERE transfer_id=$1 AND book_id=$2 AND received+restored+$3<=dispatched', [tid, book, q]);
      if (!r.rowCount) throw new ConflictException('Receipt exceeds dispatch');
      await move(c, a, t.destination_id, book, q, 'transfer_receipt', id);
      await closeIfSettled(c, a, tid);
      return { id };
    });
  }

  /** Receive every pending quantity on a challan in one step. */
  @Post('transfers/receive-all') async receiveAll(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const tid = uuid(b.transferId);
    return operation(a, b, 'receiveAll', async (c, id) => {
      const t = await lockTransfer(c, tid);
      await access(c, a, t.destination_id, receiverRoles(t.destination_kind));
      const pending = (await c.query(`SELECT book_id, dispatched-received-restored AS qty FROM transfer_lines
        WHERE transfer_id=$1 AND received+restored<dispatched ORDER BY book_id FOR UPDATE`, [tid])).rows;
      if (!pending.length) throw new ConflictException('Nothing pending on this transfer');
      for (const p of pending) {
        await c.query('UPDATE transfer_lines SET received=received+$3 WHERE transfer_id=$1 AND book_id=$2', [tid, p.book_id, p.qty]);
        await move(c, a, t.destination_id, p.book_id, p.qty, 'transfer_receipt', id);
      }
      await closeIfSettled(c, a, tid);
      return { id, transferId: tid, received: pending.map((p: any) => ({ bookId: p.book_id, quantity: p.qty })) };
    });
  }

  /**
   * Close a challan that will not be fully received. Shortfall needs an explanation.
   * restoreToSource (admin only) writes the shortfall back to the source, e.g. books never left the godown.
   */
  @Post('transfers/close') async close(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const tid = uuid(b.transferId);
    const notes = optText(b.notes);
    const restore = b.restoreToSource === true;
    return operation(a, b, 'transferClose', async (c, id) => {
      const t = await lockTransfer(c, tid);
      if (restore) admin(a); else await access(c, a, t.destination_id, receiverRoles(t.destination_kind));
      const pending = (await c.query(`SELECT book_id, dispatched-received-restored AS qty FROM transfer_lines
        WHERE transfer_id=$1 AND received+restored<dispatched ORDER BY book_id FOR UPDATE`, [tid])).rows;
      if (pending.length && !notes) throw new BadRequestException('Notes required to close a transfer with shortage');
      if (restore) {
        for (const p of pending) {
          await c.query('UPDATE transfer_lines SET restored=restored+$3 WHERE transfer_id=$1 AND book_id=$2', [tid, p.book_id, p.qty]);
          await move(c, a, t.source_id, p.book_id, p.qty, 'transit_restore', id);
        }
      }
      await c.query('UPDATE transfers SET closed_at=now(), closed_by=$2, close_notes=$3 WHERE id=$1', [tid, a.id, notes]);
      await transferDone(c, a.id, tid, pending.reduce((n: number, p: any) => n + p.qty, 0), 0, false);
      return { id, transferId: tid, restoredToSource: restore, shortLines: pending.map((p: any) => ({ bookId: p.book_id, quantity: p.qty })) };
    });
  }

  // ---------- Goods receipts (new supply into a godown) ----------

  @Post('receipts/batch') async receiptBatch(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const loc = uuid(b.locationId);
    const lines = parseLines(b.lines);
    const supplier = optText(b.supplier, 200), invoice = optText(b.invoiceRef, 100), notes = optText(b.notes);
    return operation(a, b, 'receiptBatch', async (c, id) => {
      await access(c, a, loc, ['godown_manager']);
      if ((await locationKind(c, loc)) !== 'godown') throw new BadRequestException('Receipts go into a godown');
      await assertBooks(c, lines.map(l => l.book));
      await c.query('INSERT INTO goods_receipts(id,location_id,supplier,invoice_ref,notes,created_by) VALUES($1,$2,$3,$4,$5,$6)', [id, loc, supplier, invoice, notes, a.id]);
      for (const l of lines) {
        await c.query('INSERT INTO goods_receipt_lines(receipt_id,book_id,quantity) VALUES($1,$2,$3)', [id, l.book, l.q]);
        await move(c, a, loc, l.book, l.q, 'receipt', id);
      }
      return { id, lineCount: lines.length, units: lines.reduce((s, l) => s + l.q, 0) };
    });
  }

  @Get('receipts') async receipts(@Headers('authorization') h: string) {
    const a = await auth(h);
    return (await pool.query(`SELECT r.*, l.name AS location_name, w.username AS created_by_username,
        (SELECT count(*)::int FROM goods_receipt_lines x WHERE x.receipt_id=r.id) AS line_count,
        (SELECT coalesce(sum(quantity),0)::int FROM goods_receipt_lines x WHERE x.receipt_id=r.id) AS units
      FROM goods_receipts r JOIN locations l ON l.id=r.location_id JOIN staff w ON w.id=r.created_by
      WHERE $2 IN ('super_admin','auditor') OR EXISTS(SELECT 1 FROM staff_locations x WHERE x.staff_id=$1 AND x.location_id=r.location_id)
      ORDER BY r.created_at DESC LIMIT 200`, [a.id, a.role])).rows;
  }

  // ---------- Adjustments (admin only) ----------

  /**
   * Changes quantities by hand and keeps who did it, from what to what.
   *   lines: [{bookId, delta}]         so many more or less
   *   lines: [{bookId, to, seen?}]     the new quantity; seen = the quantity the admin saw, refused when it changed meanwhile
   *   clear: true                      every book of this place becomes 0
   *   counterpartId                    the books come from, or go back to, this other place (a stall and a godown)
   */
  @Post('adjustments') async adjust(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    admin(a);
    const loc = uuid(b.locationId), other = b.counterpartId ? uuid(b.counterpartId) : null;
    if (other === loc) throw new BadRequestException('Choose two different places');
    if (!ADJUST_REASONS.includes(b.reason)) throw new BadRequestException('reason must be one of ' + ADJUST_REASONS.join(', '));
    const notes = str(b.notes, 2000), clear = b.clear === true;
    if (!clear && (!Array.isArray(b.lines) || !b.lines.length || b.lines.length > MAX_LINES)) throw new BadRequestException('lines required');
    const whole = (v: any) => Number.isInteger(v) && v >= 0 && v <= 1000000;
    const lines: { book: string; d?: number; to?: number; seen?: number }[] = clear ? [] : b.lines.map((x: any) => {
      const book = uuid(x?.bookId);
      if (x.to !== undefined) {
        if (!whole(x.to) || (x.seen !== undefined && !whole(x.seen))) throw new BadRequestException('The quantity must be 0 or more');
        return { book, to: x.to, seen: x.seen };
      }
      const d = x?.delta;
      if (!Number.isInteger(d) || d === 0 || Math.abs(d) > 1000000) throw new BadRequestException('delta must be a non-zero integer');
      return { book, d };
    }).sort((x: any, y: any) => x.book.localeCompare(y.book));
    if (new Set(lines.map(l => l.book)).size !== lines.length) throw new BadRequestException('Duplicate book in lines');
    return operation(a, b, 'adjustment', async (c, id) => {
      await locationKind(c, loc);
      if (other) await locationKind(c, other);
      if (!clear) await assertBooks(c, lines.map(l => l.book));
      const now = new Map<string, number>((await c.query('SELECT book_id, quantity FROM stock WHERE location_id=$1 AND ($3 OR book_id=ANY($2::uuid[])) ORDER BY book_id FOR UPDATE',
        [loc, lines.map(l => l.book), clear])).rows.map((r: any) => [r.book_id, num(r.quantity)]));
      const todo = clear ? [...now].filter(([, q]) => q > 0).map(([book, q]) => ({ book, d: -q })) : lines.map(l => {
        const q = now.get(l.book) ?? 0;
        if (l.seen !== undefined && l.seen !== q) throw new ConflictException(`The stock changed meanwhile: it is ${q} now, not ${l.seen}. Check it and save again`);
        return { book: l.book, d: l.to !== undefined ? l.to - q : l.d! };
      }).filter(l => l.d !== 0);
      if (!todo.length) throw new BadRequestException(clear ? 'There is no stock to clear here' : 'Nothing changed');
      await c.query('INSERT INTO stock_adjustments(id,location_id,reason,notes,created_by,counterpart_id) VALUES($1,$2,$3,$4,$5,$6)', [id, loc, b.reason, notes, a.id, other]);
      for (const l of todo) {
        const q = now.get(l.book) ?? 0;
        await move(c, a, loc, l.book, l.d, 'adjustment', id);
        if (other) await move(c, a, other, l.book, -l.d, 'adjustment', id);
        await c.query('INSERT INTO stock_adjustment_lines(adjustment_id,book_id,delta,from_qty,to_qty) VALUES($1,$2,$3,$4,$5)', [id, l.book, l.d, q, q + l.d]);
      }
      return { id, lineCount: todo.length, netDelta: todo.reduce((n, l) => n + l.d, 0) };
    });
  }

  /** History of changes by hand. ?locationId= for one place (as either side of a move). */
  @Get('adjustments') async adjustments(@Headers('authorization') h: string, @Query('locationId') place?: string) {
    const a = await auth(h);
    if (!['super_admin', 'auditor'].includes(a.role)) throw new ForbiddenException();
    return (await pool.query(`SELECT j.*, l.name AS location_name, o.name AS counterpart_name, w.username AS created_by_username,
        coalesce(p.full_name, w.display_name, w.username) AS created_by_name,
        coalesce((SELECT json_agg(json_build_object('bookId',x.book_id,'title',bk.title,'language',bk.language,'delta',x.delta,'from',x.from_qty,'to',x.to_qty) ORDER BY bk.title)
          FROM stock_adjustment_lines x JOIN books bk ON bk.id=x.book_id WHERE x.adjustment_id=j.id),'[]') AS lines
      FROM stock_adjustments j JOIN locations l ON l.id=j.location_id LEFT JOIN locations o ON o.id=j.counterpart_id
      JOIN staff w ON w.id=j.created_by LEFT JOIN staff_profiles p ON p.staff_id=w.id
      WHERE $1::uuid IS NULL OR $1 IN (j.location_id, j.counterpart_id)
      ORDER BY j.created_at DESC LIMIT 200`, [place ? uuid(place) : null])).rows;
  }

  // ---------- Physical stock counts ----------

  @Post('stock-counts') async startCount(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const loc = uuid(b.locationId);
    const notes = optText(b.notes);
    return operation(a, b, 'countStart', async (c, id) => {
      const kind = await locationKind(c, loc);
      await access(c, a, loc, counterRoles(kind));
      await c.query('SELECT id FROM locations WHERE id=$1 FOR UPDATE', [loc]);
      if ((await c.query("SELECT 1 FROM stock_counts WHERE location_id=$1 AND status='open'", [loc])).rowCount) throw new ConflictException('A stock count is already open for this location');
      await c.query('INSERT INTO stock_counts(id,location_id,notes,created_by) VALUES($1,$2,$3,$4)', [id, loc, notes, a.id]);
      return { id, locationId: loc, status: 'open' };
    });
  }

  /** Record counted quantities. Re-counting a book overwrites its line and re-snapshots system_qty. */
  @Post('stock-counts/lines') async countLines(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const cid = uuid(b.countId);
    if (!Array.isArray(b.lines) || !b.lines.length || b.lines.length > MAX_LINES) throw new BadRequestException('lines required');
    const lines = b.lines.map((x: any) => ({ book: uuid(x?.bookId), q: qty(x?.countedQty, 0) })).sort((x: any, y: any) => x.book.localeCompare(y.book));
    if (new Set(lines.map((l: any) => l.book)).size !== lines.length) throw new BadRequestException('Duplicate book in lines');
    return operation(a, b, 'countLines', async (c, id) => {
      const k = await lockOpenCount(c, a, cid);
      await assertBooks(c, lines.map((l: any) => l.book));
      for (const l of lines) {
        const sys = (await c.query('SELECT quantity FROM stock WHERE location_id=$1 AND book_id=$2 FOR UPDATE', [k.location_id, l.book])).rows[0]?.quantity ?? 0;
        await c.query(`INSERT INTO stock_count_lines(count_id,book_id,system_qty,counted_qty,counted_by) VALUES($1,$2,$3,$4,$5)
          ON CONFLICT(count_id,book_id) DO UPDATE SET system_qty=EXCLUDED.system_qty, counted_qty=EXCLUDED.counted_qty, counted_by=EXCLUDED.counted_by, counted_at=now()`,
          [cid, l.book, sys, l.q, a.id]);
      }
      return { id, countId: cid, recorded: lines.length };
    });
  }

  /** Admin approves: each counted line posts (counted - system_qty) as a 'count' movement. Uncounted books are untouched. */
  @Post('stock-counts/approve') async approveCount(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    admin(a);
    const cid = uuid(b.countId);
    return operation(a, b, 'countApprove', async (c, id) => {
      const k = await lockOpenCount(c, a, cid);
      const diffs = (await c.query('SELECT book_id, counted_qty-system_qty AS delta FROM stock_count_lines WHERE count_id=$1 AND counted_qty<>system_qty ORDER BY book_id', [cid])).rows;
      for (const d of diffs) await move(c, a, k.location_id, d.book_id, d.delta, 'count', cid);
      await c.query("UPDATE stock_counts SET status='approved', finalized_by=$2, finalized_at=now() WHERE id=$1", [cid, a.id]);
      return { id, countId: cid, adjustedLines: diffs.length, netDelta: diffs.reduce((s: number, d: any) => s + d.delta, 0) };
    });
  }

  @Post('stock-counts/cancel') async cancelCount(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    const cid = uuid(b.countId);
    return operation(a, b, 'countCancel', async (c, id) => {
      await lockOpenCount(c, a, cid);
      await c.query("UPDATE stock_counts SET status='cancelled', finalized_by=$2, finalized_at=now() WHERE id=$1", [cid, a.id]);
      return { id, countId: cid, status: 'cancelled' };
    });
  }

  @Get('stock-counts') async counts(@Headers('authorization') h: string) {
    const a = await auth(h);
    return (await pool.query(`SELECT k.*, l.name AS location_name,
        (SELECT count(*)::int FROM stock_count_lines x WHERE x.count_id=k.id) AS lines_counted,
        (SELECT count(*)::int FROM stock_count_lines x WHERE x.count_id=k.id AND x.counted_qty<>x.system_qty) AS lines_with_difference
      FROM stock_counts k JOIN locations l ON l.id=k.location_id
      WHERE $2 IN ('super_admin','auditor') OR EXISTS(SELECT 1 FROM staff_locations x WHERE x.staff_id=$1 AND x.location_id=k.location_id)
      ORDER BY k.created_at DESC LIMIT 200`, [a.id, a.role])).rows;
  }

  @Get('stock-counts/:id') async count(@Headers('authorization') h: string, @Param('id') idParam: string) {
    const a = await auth(h);
    const id = uuid(idParam);
    const k = (await pool.query('SELECT k.*, l.name AS location_name FROM stock_counts k JOIN locations l ON l.id=k.location_id WHERE k.id=$1', [id])).rows[0];
    if (!k) throw new NotFoundException();
    await assertLocationAccess(a, k.location_id);
    const lines = (await pool.query(`SELECT x.book_id AS "bookId", b.title, b.sku, b.language, x.system_qty, x.counted_qty,
        (x.counted_qty-x.system_qty) AS difference, w.username AS counted_by, x.counted_at
      FROM stock_count_lines x JOIN books b ON b.id=x.book_id JOIN staff w ON w.id=x.counted_by
      WHERE x.count_id=$1 ORDER BY abs(x.counted_qty-x.system_qty) DESC, b.title`, [id])).rows;
    return { ...k, lines };
  }

  // ---------- Ledger ----------

  /** Movement history for one book at one location, newest first, with the running balance after each movement. */
  @Get('ledger') async ledger(@Headers('authorization') h: string, @Query() q: any) {
    const a = await auth(h);
    const loc = uuid(q.locationId), book = uuid(q.bookId);
    const limit = q.limit === undefined ? 200 : Number(q.limit);
    if (!Number.isInteger(limit) || limit < 1 || limit > 1000) throw new BadRequestException('limit must be 1-1000');
    await assertLocationAccess(a, loc);
    const current = num((await pool.query('SELECT quantity FROM stock WHERE location_id=$1 AND book_id=$2', [loc, book])).rows[0]?.quantity);
    const rows = (await pool.query(`SELECT * FROM (
        SELECT m.id, m.delta, m.kind, m.reference_id, m.created_at, w.username AS actor,
               sum(m.delta) OVER (ORDER BY m.id) AS balance
        FROM inventory_movements m JOIN staff w ON w.id=m.actor_id
        WHERE m.location_id=$1 AND m.book_id=$2) x
      ORDER BY id DESC LIMIT $3`, [loc, book, limit])).rows;
    const ledgerTotal = rows.length ? num(rows[0].balance) : 0;
    // Stock loaded before the ledger existed (initial onboarding) has no movements; report it instead of hiding it.
    const unrecordedOpening = current - ledgerTotal;
    return {
      locationId: loc, bookId: book, currentQty: current, unrecordedOpening,
      movements: rows.map((r: any) => ({ ...r, id: num(r.id), balance: num(r.balance) + unrecordedOpening })),
    };
  }
}
