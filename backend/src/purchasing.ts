// Purchasing: suppliers, purchase orders with super-admin approval, receiving goods against an order with the
// supplier's bill, and paying suppliers (typed in, or reported by RazorpayX payout webhooks).
//
//   Roles: BBT admin (bbt_admin) and super admin buy, receive and pay; only the super admin approves orders;
//   the auditor can look at everything.
//   Order life: draft → pending (waiting for approval) → approved | rejected → receiving → received | closed,
//   or cancelled before anything arrives. Rejected orders can be edited (back to draft) and sent again.
//   Money: due = bills − payments (cancelled payments do not count). Stock: only good copies enter the godown.
import { Body, Controller, Get, Post, Headers, Param, Query, Req, BadRequestException, ConflictException, ForbiddenException, NotFoundException, UnauthorizedException } from '@nestjs/common';
import type { RawBodyRequest } from '@nestjs/common';
import { createHmac, randomUUID, timingSafeEqual } from 'node:crypto';
import { pool, uuid, str, qty, auth, operation, move, num } from './core';
import type { Actor, PoolClient } from './core';

const BUYERS = ['super_admin', 'bbt_admin'];
const VIEWERS = [...BUYERS, 'auditor'];
const METHODS = ['bank_transfer', 'upi', 'cheque', 'cash', 'razorpayx'];
const MAX_LINES = 500;
const IST_TODAY = `(now() AT TIME ZONE 'Asia/Kolkata')::date`;

function buyer(a: Actor) { if (!BUYERS.includes(a.role)) throw new ForbiddenException('Only the BBT admin or super admin can do this'); }
function viewer(a: Actor) { if (!VIEWERS.includes(a.role)) throw new ForbiddenException(); }
function approver(a: Actor) { if (a.role !== 'super_admin') throw new ForbiddenException('Only the super admin can approve orders'); }

function optText(v: any, max = 2000): string | null {
  if (v === undefined || v === null || v === '') return null;
  if (typeof v !== 'string' || v.length > max) throw new BadRequestException('Invalid text');
  return v.trim() || null;
}
function optDay(v: any): string | null {
  if (v === undefined || v === null || v === '') return null;
  if (typeof v !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(v)) throw new BadRequestException('Invalid date');
  return v;
}
function count(v: any, name: string): number {
  if (v === undefined || v === null || v === '') return 0;
  if (!Number.isInteger(v) || v < 0 || v > 1000000) throw new BadRequestException(`Invalid ${name}`);
  return v;
}
function paise(v: any, name = 'amount'): number {
  if (!Number.isSafeInteger(v) || v < 0 || v > 100_000_000_000) throw new BadRequestException(`Invalid ${name}`);
  return v;
}
export const poNo = (n: any) => 'PO-' + String(num(n)).padStart(4, '0');
export const grnNo = (n: any) => 'GRN-' + String(num(n)).padStart(4, '0');

const SUPPLIER_FIELDS: [string, string, number][] = [
  ['contactPerson', 'contact_person', 120], ['phone', 'phone', 30], ['email', 'email', 120], ['gstin', 'gstin', 20],
  ['address', 'address', 1000], ['bankAccountName', 'bank_account_name', 120], ['bankAccountNumber', 'bank_account_number', 40],
  ['bankIfsc', 'bank_ifsc', 20], ['bankName', 'bank_name', 120], ['upiId', 'upi_id', 100], ['notes', 'notes', 2000],
];

/** Money per supplier: billed, paid (not cancelled), due, and the value of orders still open. */
const MONEY = `
  coalesce((SELECT sum(amount_paise) FROM purchase_bills pb WHERE pb.supplier_id=s.id),0)::bigint AS billed_paise,
  coalesce((SELECT sum(amount_paise) FROM supplier_payments sp WHERE sp.supplier_id=s.id AND sp.voided_at IS NULL),0)::bigint AS paid_paise,
  coalesce((SELECT sum(l.quantity::bigint*l.unit_cost_paise) FROM purchase_orders po JOIN purchase_order_lines l ON l.po_id=po.id
     WHERE po.supplier_id=s.id AND po.status IN ('pending','approved','receiving')),0)::bigint AS open_order_paise,
  (SELECT count(*) FROM purchase_orders po WHERE po.supplier_id=s.id AND po.status IN ('draft','pending','approved','receiving'))::int AS open_orders,
  (SELECT count(*) FROM supplier_books sb WHERE sb.supplier_id=s.id)::int AS book_count`;

function money(r: any) {
  const billed = num(r.billed_paise), paid = num(r.paid_paise);
  return { ...r, billed_paise: billed, paid_paise: paid, due_paise: billed - paid, open_order_paise: num(r.open_order_paise) };
}

const PO_LIST = `SELECT po.id, po.po_no, po.status, po.supplier_id, s.name AS supplier_name, po.location_id, l.name AS location_name,
    po.expected_date::text AS expected_date, po.notes, po.created_at, po.submitted_at, po.decided_at, po.decision_note,
    cb.username AS created_by_name, db.username AS decided_by_name,
    (SELECT count(*) FROM purchase_order_lines x WHERE x.po_id=po.id AND x.quantity>0)::int AS line_count,
    (SELECT coalesce(sum(quantity),0) FROM purchase_order_lines x WHERE x.po_id=po.id)::int AS ordered_qty,
    (SELECT coalesce(sum(received_qty),0) FROM purchase_order_lines x WHERE x.po_id=po.id)::int AS received_qty,
    (SELECT coalesce(sum(quantity::bigint*unit_cost_paise),0) FROM purchase_order_lines x WHERE x.po_id=po.id)::bigint AS total_paise
  FROM purchase_orders po JOIN suppliers s ON s.id=po.supplier_id JOIN locations l ON l.id=po.location_id
  JOIN staff cb ON cb.id=po.created_by LEFT JOIN staff db ON db.id=po.decided_by`;

const poView = (r: any) => ({ ...r, po_label: poNo(r.po_no), total_paise: num(r.total_paise) });

async function lockPo(c: PoolClient, id: string) {
  const po = (await c.query('SELECT * FROM purchase_orders WHERE id=$1 FOR UPDATE', [id])).rows[0];
  if (!po) throw new NotFoundException('Unknown purchase order');
  return po;
}

async function activeSupplier(c: PoolClient, id: string) {
  const s = (await c.query('SELECT * FROM suppliers WHERE id=$1', [id])).rows[0];
  if (!s) throw new BadRequestException('Unknown supplier');
  if (!s.active) throw new ConflictException(`${s.name} is switched off`);
  return s;
}

/** Writes a supplier payment and returns it (amount checks happen in the callers). */
async function insertPayment(c: PoolClient, p: { id: string; supplierId: string; billId: string | null; amount: number; paidOn: string; method: string; reference: string | null; notes: string | null; source: string; by: string | null }) {
  await c.query(`INSERT INTO supplier_payments(id,supplier_id,bill_id,amount_paise,paid_on,method,reference,notes,source,created_by)
    VALUES($1,$2,$3,$4,$5,$6,$7,$8,$9,$10)`, [p.id, p.supplierId, p.billId, p.amount, p.paidOn, p.method, p.reference, p.notes, p.source, p.by]);
}

async function billBelongs(c: PoolClient, billId: string, supplierId: string) {
  const b = (await c.query(`SELECT pb.*, coalesce((SELECT sum(amount_paise) FROM supplier_payments sp WHERE sp.bill_id=pb.id AND sp.voided_at IS NULL),0)::bigint AS paid
    FROM purchase_bills pb WHERE pb.id=$1`, [billId])).rows[0];
  if (!b || b.supplier_id !== supplierId) throw new BadRequestException('That bill is not from this supplier');
  return { ...b, due: num(b.amount_paise) - num(b.paid) };
}

// ---------- RazorpayX payouts ----------

function payoutSecret() { return process.env.RAZORPAYX_WEBHOOK_SECRET || process.env.RAZORPAY_WEBHOOK_SECRET || ''; }

function verifyPayoutSignature(raw: Buffer | undefined, sig: string | undefined): boolean {
  const secret = payoutSecret();
  if (!secret || !raw || !sig) return false;
  const want = createHmac('sha256', secret).update(raw).digest('hex');
  const a = Buffer.from(want), b = Buffer.from(String(sig));
  return a.length === b.length && timingSafeEqual(a, b);
}

const isUuid = (v: any) => typeof v === 'string' && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(v);

/**
 * Records a RazorpayX payout event. Processed payouts that name a supplier in their notes
 * (notes.supplier_id, optional notes.bill_id) become a supplier payment at once; others wait in
 * "Payouts to match". A reversed payout cancels the payment it had created.
 */
export async function recordPayout(event: string, e: any) {
  if (!e?.id) return { ignored: 'no payout' };
  const id = String(e.id), status = String(e.status || event.replace('payout.', ''));
  const notes = e.notes && typeof e.notes === 'object' && !Array.isArray(e.notes) ? e.notes : {};
  const beneficiary = e.fund_account?.contact?.name || e.fund_account?.bank_account?.name || e.fund_account_id || null;
  const c = await pool.connect();
  try {
    await c.query('BEGIN');
    await c.query(`INSERT INTO bank_payouts(payout_id,amount_paise,status,utr,mode,purpose,beneficiary,notes) VALUES($1,$2,$3,$4,$5,$6,$7,$8)
      ON CONFLICT (payout_id) DO UPDATE SET status=EXCLUDED.status, utr=coalesce(EXCLUDED.utr,bank_payouts.utr), updated_at=now()`,
      [id, num(e.amount), status, e.utr ? String(e.utr) : null, e.mode ? String(e.mode) : null, e.purpose ? String(e.purpose) : null, beneficiary, JSON.stringify(notes)]);
    const row = (await c.query('SELECT * FROM bank_payouts WHERE payout_id=$1 FOR UPDATE', [id])).rows[0];
    let result: any = { recorded: status };
    if (status === 'processed' && !row.payment_id && isUuid(notes.supplier_id)) {
      const s = (await c.query('SELECT id FROM suppliers WHERE id=$1', [notes.supplier_id])).rows[0];
      if (s) {
        let billId: string | null = null;
        if (isUuid(notes.bill_id) && (await c.query('SELECT 1 FROM purchase_bills WHERE id=$1 AND supplier_id=$2', [notes.bill_id, s.id])).rowCount) billId = notes.bill_id;
        const pid = randomUUID();
        await insertPayment(c, { id: pid, supplierId: s.id, billId, amount: num(e.amount), paidOn: new Date().toLocaleDateString('en-CA', { timeZone: 'Asia/Kolkata' }),
          method: 'razorpayx', reference: e.utr ? String(e.utr) : id, notes: `RazorpayX payout ${id}`, source: 'razorpayx', by: null });
        await c.query('UPDATE bank_payouts SET payment_id=$2 WHERE payout_id=$1', [id, pid]);
        result = { recorded: status, paymentId: pid };
      }
    }
    if (['reversed', 'failed', 'rejected', 'cancelled'].includes(status) && row.payment_id) {
      await c.query(`UPDATE supplier_payments SET voided_at=now(), void_reason=$2 WHERE id=$1 AND voided_at IS NULL`, [row.payment_id, `RazorpayX payout ${status}`]);
      result = { recorded: status, voided: row.payment_id };
    }
    await c.query('COMMIT');
    return result;
  } catch (err) {
    await c.query('ROLLBACK');
    throw err;
  } finally {
    c.release();
  }
}

@Controller()
export class PurchasingApi {
  // ---------- Overview ----------

  /** Numbers for the home screens: what waits for approval, receiving and payment. */
  @Get('purchasing/summary')
  async summary(@Headers('authorization') h: string) {
    const a = await auth(h);
    viewer(a);
    const r = (await pool.query(`SELECT
        (SELECT count(*) FROM purchase_orders WHERE status='draft')::int AS drafts,
        (SELECT count(*) FROM purchase_orders WHERE status='pending')::int AS pending_approval,
        (SELECT count(*) FROM purchase_orders WHERE status='rejected')::int AS rejected,
        (SELECT count(*) FROM purchase_orders WHERE status IN ('approved','receiving'))::int AS to_receive,
        (SELECT count(*) FROM suppliers WHERE active)::int AS suppliers,
        coalesce((SELECT sum(amount_paise) FROM purchase_bills),0)::bigint AS billed_paise,
        coalesce((SELECT sum(amount_paise) FROM supplier_payments WHERE voided_at IS NULL),0)::bigint AS paid_paise,
        (SELECT count(*) FROM purchase_bills pb WHERE pb.amount_paise > coalesce((SELECT sum(amount_paise) FROM supplier_payments sp WHERE sp.bill_id=pb.id AND sp.voided_at IS NULL),0))::int AS unpaid_bills,
        (SELECT count(*) FROM bank_payouts WHERE status='processed' AND payment_id IS NULL AND NOT ignored)::int AS payouts_to_match`)).rows[0];
    return { ...r, billed_paise: num(r.billed_paise), paid_paise: num(r.paid_paise), due_paise: num(r.billed_paise) - num(r.paid_paise) };
  }

  // ---------- Suppliers ----------

  @Get('suppliers')
  async suppliers(@Headers('authorization') h: string) {
    const a = await auth(h);
    viewer(a);
    return (await pool.query(`SELECT s.*, ${MONEY} FROM suppliers s ORDER BY s.active DESC, lower(s.name)`)).rows.map(money);
  }

  /** One supplier with their books, orders, bills (with paid / due) and payments. */
  @Get('suppliers/:id')
  async supplier(@Headers('authorization') h: string, @Param('id') raw: string) {
    const a = await auth(h);
    viewer(a);
    const id = uuid(raw);
    const s = (await pool.query(`SELECT s.*, ${MONEY} FROM suppliers s WHERE s.id=$1`, [id])).rows[0];
    if (!s) throw new NotFoundException('Unknown supplier');
    const books = (await pool.query(`SELECT sb.book_id, sb.cost_paise, sb.supplier_code, b.title, b.sku, b.language, b.active,
        coalesce((SELECT sum(st.quantity) FROM stock st WHERE st.book_id=b.id),0)::int AS stock_qty
      FROM supplier_books sb JOIN books b ON b.id=sb.book_id WHERE sb.supplier_id=$1 ORDER BY b.title, b.language`, [id])).rows;
    const orders = (await pool.query(PO_LIST + ' WHERE po.supplier_id=$1 ORDER BY po.created_at DESC LIMIT 200', [id])).rows.map(poView);
    const bills = (await pool.query(`SELECT pb.id, pb.grn_no, pb.bill_no, pb.bill_date::text AS bill_date, pb.amount_paise, pb.po_id, po.po_no, pb.created_at,
        coalesce((SELECT sum(amount_paise) FROM supplier_payments sp WHERE sp.bill_id=pb.id AND sp.voided_at IS NULL),0)::bigint AS paid_paise
      FROM purchase_bills pb JOIN purchase_orders po ON po.id=pb.po_id WHERE pb.supplier_id=$1 ORDER BY pb.bill_date DESC, pb.created_at DESC LIMIT 300`, [id])).rows
      .map((b: any) => ({ ...b, amount_paise: num(b.amount_paise), paid_paise: num(b.paid_paise), due_paise: num(b.amount_paise) - num(b.paid_paise), grn_label: grnNo(b.grn_no), po_label: poNo(b.po_no) }));
    const payments = (await pool.query(`SELECT sp.*, sp.paid_on::text AS paid_on, pb.bill_no, st.username AS created_by_name
      FROM supplier_payments sp LEFT JOIN purchase_bills pb ON pb.id=sp.bill_id LEFT JOIN staff st ON st.id=sp.created_by
      WHERE sp.supplier_id=$1 ORDER BY sp.paid_on DESC, sp.created_at DESC LIMIT 300`, [id])).rows.map((p: any) => ({ ...p, amount_paise: num(p.amount_paise) }));
    return { supplier: money(s), books, orders, bills, payments };
  }

  /** Add (no id) or edit a supplier. Name must be unique; bank details are optional. */
  @Post('suppliers/save')
  async saveSupplier(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    buyer(a);
    const id = b.id ? uuid(b.id) : null;
    const name = str(b.name, 160);
    const vals = SUPPLIER_FIELDS.map(([k, , max]) => optText(b[k], max));
    const ifsc = vals[SUPPLIER_FIELDS.findIndex(f => f[0] === 'bankIfsc')];
    if (ifsc && !/^[A-Za-z]{4}0[A-Za-z0-9]{6}$/.test(ifsc)) throw new BadRequestException('IFSC looks wrong (example: HDFC0001234)');
    const active = typeof b.active === 'boolean' ? b.active : true;
    return operation(a, b, 'supplierSave', async (c, rid) => {
      const clash = (await c.query('SELECT id FROM suppliers WHERE lower(name)=lower($1) AND ($2::uuid IS NULL OR id<>$2)', [name, id])).rows[0];
      if (clash) throw new ConflictException(`A supplier named ${name} already exists`);
      const cols = SUPPLIER_FIELDS.map(f => f[1]);
      if (id) {
        const sets = cols.map((col, i) => `${col}=$${i + 3}`).join(', ');
        const r = await c.query(`UPDATE suppliers SET name=$2, ${sets}, active=$${cols.length + 3}, updated_at=now() WHERE id=$1 RETURNING id`, [id, name, ...vals, active]);
        if (!r.rowCount) throw new NotFoundException('Unknown supplier');
        return { id: rid, supplierId: id };
      }
      const sid = randomUUID();
      await c.query(`INSERT INTO suppliers(id,name,${cols.join(',')},active,created_by) VALUES($1,$2,${cols.map((_, i) => '$' + (i + 3)).join(',')},$${cols.length + 3},$${cols.length + 4})`,
        [sid, name, ...vals, active, a.id]);
      return { id: rid, supplierId: sid };
    });
  }

  /** Add books to a supplier's list (or update their cost). */
  @Post('suppliers/books')
  async supplierBooks(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    buyer(a);
    const sid = uuid(b.supplierId);
    if (!Array.isArray(b.lines) || !b.lines.length || b.lines.length > MAX_LINES) throw new BadRequestException(`lines must have 1-${MAX_LINES} entries`);
    const lines = b.lines.map((x: any) => ({ book: uuid(x?.bookId), cost: x?.costPaise === undefined || x?.costPaise === null ? null : paise(x.costPaise, 'cost'), code: optText(x?.supplierCode, 60) }));
    return operation(a, b, 'supplierBooks', async (c, rid) => {
      await activeSupplier(c, sid);
      for (const l of lines) {
        if (!(await c.query('SELECT 1 FROM books WHERE id=$1', [l.book])).rowCount) throw new BadRequestException('Unknown book');
        await c.query(`INSERT INTO supplier_books(supplier_id,book_id,cost_paise,supplier_code) VALUES($1,$2,coalesce($3,0),$4)
          ON CONFLICT (supplier_id,book_id) DO UPDATE SET cost_paise=coalesce($3,supplier_books.cost_paise), supplier_code=coalesce($4,supplier_books.supplier_code)`,
          [sid, l.book, l.cost, l.code]);
      }
      return { id: rid, supplierId: sid, saved: lines.length };
    });
  }

  @Post('suppliers/books/remove')
  async removeSupplierBook(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    buyer(a);
    const sid = uuid(b.supplierId), book = uuid(b.bookId);
    return operation(a, b, 'supplierBookRemove', async (c, rid) => {
      await c.query('DELETE FROM supplier_books WHERE supplier_id=$1 AND book_id=$2', [sid, book]);
      return { id: rid };
    });
  }

  // ---------- Purchase orders ----------

  @Get('purchase-orders')
  async orders(@Headers('authorization') h: string, @Query() q: any) {
    const a = await auth(h);
    viewer(a);
    const statuses = typeof q.status === 'string' && q.status ? q.status.split(',').slice(0, 8) : null;
    return (await pool.query(PO_LIST + ' WHERE ($1::text[] IS NULL OR po.status = ANY($1)) ORDER BY po.created_at DESC LIMIT 500', [statuses])).rows.map(poView);
  }

  /** One order: header, supplier (with bank details, for the printed order), lines with what arrived, bills, history. */
  @Get('purchase-orders/:id')
  async order(@Headers('authorization') h: string, @Param('id') raw: string) {
    const a = await auth(h);
    viewer(a);
    const id = uuid(raw);
    const po = (await pool.query(PO_LIST + ' WHERE po.id=$1', [id])).rows[0];
    if (!po) throw new NotFoundException('Unknown purchase order');
    const extra = (await pool.query(`SELECT po.submitted_at, po.closed_at, po.close_note, sb.username AS submitted_by_name, cl.username AS closed_by_name
      FROM purchase_orders po LEFT JOIN staff sb ON sb.id=po.submitted_by LEFT JOIN staff cl ON cl.id=po.closed_by WHERE po.id=$1`, [id])).rows[0];
    const supplier = (await pool.query('SELECT * FROM suppliers WHERE id=$1', [po.supplier_id])).rows[0];
    const lines = (await pool.query(`SELECT l.book_id, l.quantity, l.unit_cost_paise, l.received_qty, l.damaged_qty, b.title, b.sku, b.language
      FROM purchase_order_lines l JOIN books b ON b.id=l.book_id WHERE l.po_id=$1 ORDER BY (l.quantity=0), b.title, b.language`, [id])).rows;
    const bills = (await pool.query(`SELECT pb.id, pb.grn_no, pb.bill_no, pb.bill_date::text AS bill_date, pb.amount_paise, pb.notes, pb.created_at, st.username AS created_by_name,
        coalesce((SELECT sum(amount_paise) FROM supplier_payments sp WHERE sp.bill_id=pb.id AND sp.voided_at IS NULL),0)::bigint AS paid_paise,
        coalesce((SELECT json_agg(json_build_object('bookId',x.book_id,'title',bk.title,'sku',bk.sku,'billedQty',x.billed_qty,'receivedQty',x.received_qty,
            'damagedQty',x.damaged_qty,'unitCostPaise',x.unit_cost_paise,'note',x.note) ORDER BY bk.title)
          FROM purchase_bill_lines x JOIN books bk ON bk.id=x.book_id WHERE x.bill_id=pb.id),'[]') AS lines
      FROM purchase_bills pb JOIN staff st ON st.id=pb.created_by WHERE pb.po_id=$1 ORDER BY pb.created_at`, [id])).rows
      .map((b: any) => ({ ...b, amount_paise: num(b.amount_paise), paid_paise: num(b.paid_paise), due_paise: num(b.amount_paise) - num(b.paid_paise), grn_label: grnNo(b.grn_no) }));
    return { order: { ...poView(po), ...extra }, supplier, lines, bills };
  }

  /** Create (no id) or edit an order while it is a draft or was rejected (editing a rejected order makes it a draft again). */
  @Post('purchase-orders/save')
  async saveOrder(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    buyer(a);
    const existing = b.id ? uuid(b.id) : null;
    const supplierId = uuid(b.supplierId), locationId = uuid(b.locationId);
    const expected = optDay(b.expectedDate), notes = optText(b.notes);
    if (!Array.isArray(b.lines) || !b.lines.length || b.lines.length > MAX_LINES) throw new BadRequestException('Add at least one book');
    const lines = b.lines.map((x: any) => ({ book: uuid(x?.bookId), q: qty(x?.quantity), cost: paise(x?.unitCostPaise ?? 0, 'cost') }));
    if (new Set(lines.map((l: any) => l.book)).size !== lines.length) throw new BadRequestException('A book is listed twice');
    return operation(a, b, 'poSave', async (c, rid) => {
      await activeSupplier(c, supplierId);
      if (!(await c.query("SELECT 1 FROM locations WHERE id=$1 AND kind='godown' AND active", [locationId])).rowCount) throw new BadRequestException('Deliver to a godown');
      for (const l of lines) if (!(await c.query('SELECT 1 FROM books WHERE id=$1 AND active', [l.book])).rowCount) throw new BadRequestException('Unknown or switched-off book');
      let id = existing;
      if (id) {
        const po = await lockPo(c, id);
        if (!['draft', 'rejected'].includes(po.status)) throw new ConflictException('Only a draft or rejected order can be changed');
        await c.query(`UPDATE purchase_orders SET supplier_id=$2, location_id=$3, expected_date=$4, notes=$5, status='draft', updated_at=now() WHERE id=$1`,
          [id, supplierId, locationId, expected, notes]);
        await c.query('DELETE FROM purchase_order_lines WHERE po_id=$1', [id]);
      } else {
        id = rid;
        await c.query('INSERT INTO purchase_orders(id,supplier_id,location_id,expected_date,notes,created_by) VALUES($1,$2,$3,$4,$5,$6)',
          [id, supplierId, locationId, expected, notes, a.id]);
      }
      for (const l of lines) {
        await c.query('INSERT INTO purchase_order_lines(po_id,book_id,quantity,unit_cost_paise) VALUES($1,$2,$3,$4)', [id, l.book, l.q, l.cost]);
        // Remember the book (and latest cost) on the supplier's list.
        await c.query(`INSERT INTO supplier_books(supplier_id,book_id,cost_paise) VALUES($1,$2,$3)
          ON CONFLICT (supplier_id,book_id) DO UPDATE SET cost_paise=EXCLUDED.cost_paise`, [supplierId, l.book, l.cost]);
      }
      const no = (await c.query('SELECT po_no FROM purchase_orders WHERE id=$1', [id])).rows[0].po_no;
      return { id: rid, poId: id, poLabel: poNo(no) };
    });
  }

  /** Send a draft to the super admin for approval. */
  @Post('purchase-orders/submit')
  async submit(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    buyer(a);
    const id = uuid(b.poId);
    return operation(a, b, 'poSubmit', async (c, rid) => {
      const po = await lockPo(c, id);
      if (po.status !== 'draft') throw new ConflictException('Only a draft can be sent for approval');
      if (!(await c.query('SELECT 1 FROM purchase_order_lines WHERE po_id=$1 AND quantity>0', [id])).rowCount) throw new BadRequestException('Add at least one book');
      await c.query(`UPDATE purchase_orders SET status='pending', submitted_by=$2, submitted_at=now(), decided_by=NULL, decided_at=NULL, decision_note=NULL, updated_at=now() WHERE id=$1`, [id, a.id]);
      return { id: rid, poId: id, status: 'pending' };
    });
  }

  /** Super admin: approve or reject a waiting order (a reason is needed to reject). */
  @Post('purchase-orders/decide')
  async decide(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    approver(a);
    const id = uuid(b.poId);
    if (typeof b.approve !== 'boolean') throw new BadRequestException('approve must be true or false');
    const note = optText(b.note, 1000);
    if (!b.approve && !note) throw new BadRequestException('Say why the order is rejected');
    return operation(a, b, 'poDecide', async (c, rid) => {
      const po = await lockPo(c, id);
      if (po.status !== 'pending') throw new ConflictException('This order is not waiting for approval');
      const status = b.approve ? 'approved' : 'rejected';
      await c.query('UPDATE purchase_orders SET status=$2, decided_by=$3, decided_at=now(), decision_note=$4, updated_at=now() WHERE id=$1', [id, status, a.id, note]);
      return { id: rid, poId: id, status };
    });
  }

  /** Cancel an order before anything has been received. */
  @Post('purchase-orders/cancel')
  async cancel(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    buyer(a);
    const id = uuid(b.poId), note = optText(b.note, 1000);
    return operation(a, b, 'poCancel', async (c, rid) => {
      const po = await lockPo(c, id);
      if (!['draft', 'pending', 'approved', 'rejected'].includes(po.status)) throw new ConflictException('Goods have already been received on this order');
      await c.query(`UPDATE purchase_orders SET status='cancelled', closed_by=$2, closed_at=now(), close_note=$3, updated_at=now() WHERE id=$1`, [id, a.id, note]);
      return { id: rid, poId: id, status: 'cancelled' };
    });
  }

  /** Finish an order that was only partly delivered (the rest will not come). */
  @Post('purchase-orders/close')
  async close(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    buyer(a);
    const id = uuid(b.poId), note = optText(b.note, 1000);
    if (!note) throw new BadRequestException('Say why the rest will not come');
    return operation(a, b, 'poClose', async (c, rid) => {
      const po = await lockPo(c, id);
      if (po.status !== 'receiving') throw new ConflictException('Only a partly received order can be closed');
      await c.query(`UPDATE purchase_orders SET status='closed', closed_by=$2, closed_at=now(), close_note=$3, updated_at=now() WHERE id=$1`, [id, a.id, note]);
      return { id: rid, poId: id, status: 'closed' };
    });
  }

  /**
   * Goods arrived with the supplier's bill. For each title: how many the bill says, how many good copies were counted
   * (added to the order's godown) and how many were damaged (not added). Titles not on the order can be included.
   */
  @Post('purchase-orders/receive')
  async receive(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    buyer(a);
    const id = uuid(b.poId);
    const billNo = str(b.billNo, 60), billDate = optDay(b.billDate);
    if (!billDate) throw new BadRequestException('Bill date is needed');
    const notes = optText(b.notes);
    if (!Array.isArray(b.lines) || !b.lines.length || b.lines.length > MAX_LINES) throw new BadRequestException('Add the books that arrived');
    const lines = b.lines.map((x: any) => ({
      book: uuid(x?.bookId), billed: count(x?.billedQty, 'billed count'), good: count(x?.receivedQty, 'received count'),
      damaged: count(x?.damagedQty, 'damaged count'), note: optText(x?.note, 300),
      cost: x?.unitCostPaise === undefined || x?.unitCostPaise === null ? null : paise(x.unitCostPaise, 'cost'),
    })).filter((l: any) => l.billed + l.good + l.damaged > 0);
    if (!lines.length) throw new BadRequestException('Every count is zero');
    if (new Set(lines.map((l: any) => l.book)).size !== lines.length) throw new BadRequestException('A book is listed twice');
    return operation(a, b, 'poReceive', async (c, rid) => {
      const po = await lockPo(c, id);
      if (!['approved', 'receiving'].includes(po.status)) throw new ConflictException(po.status === 'pending' ? 'This order is not approved yet' : 'This order is not open for receiving');
      const supplier = (await c.query('SELECT * FROM suppliers WHERE id=$1', [po.supplier_id])).rows[0];
      if ((await c.query('SELECT 1 FROM purchase_bills WHERE supplier_id=$1 AND lower(bill_no)=lower($2)', [po.supplier_id, billNo])).rowCount)
        throw new ConflictException(`Bill ${billNo} from ${supplier.name} is already entered`);
      let computed = 0;
      for (const l of lines) {
        if (!(await c.query('SELECT 1 FROM books WHERE id=$1', [l.book])).rowCount) throw new BadRequestException('Unknown book');
        const pl = (await c.query('SELECT unit_cost_paise FROM purchase_order_lines WHERE po_id=$1 AND book_id=$2 FOR UPDATE', [id, l.book])).rows[0];
        const known = pl ? pl.unit_cost_paise : (await c.query('SELECT cost_paise FROM supplier_books WHERE supplier_id=$1 AND book_id=$2', [po.supplier_id, l.book])).rows[0]?.cost_paise ?? 0;
        l.cost = l.cost ?? known;
        if (!pl) await c.query('INSERT INTO purchase_order_lines(po_id,book_id,quantity,unit_cost_paise) VALUES($1,$2,0,$3)', [id, l.book, l.cost]);
        await c.query('UPDATE purchase_order_lines SET received_qty=received_qty+$3, damaged_qty=damaged_qty+$4 WHERE po_id=$1 AND book_id=$2', [id, l.book, l.good, l.damaged]);
        computed += l.billed * l.cost;
      }
      const amount = b.amountPaise === undefined || b.amountPaise === null ? computed : paise(b.amountPaise, 'bill amount');
      const good = lines.filter((l: any) => l.good > 0);
      let receiptId: string | null = null;
      if (good.length) {
        receiptId = randomUUID();
        await c.query('INSERT INTO goods_receipts(id,location_id,supplier,invoice_ref,notes,created_by) VALUES($1,$2,$3,$4,$5,$6)',
          [receiptId, po.location_id, supplier.name.slice(0, 200), billNo, `${poNo(po.po_no)}${notes ? ' · ' + notes : ''}`.slice(0, 2000), a.id]);
        for (const l of good) {
          await c.query('INSERT INTO goods_receipt_lines(receipt_id,book_id,quantity) VALUES($1,$2,$3)', [receiptId, l.book, l.good]);
          await move(c, a, po.location_id, l.book, l.good, 'receipt', receiptId);
        }
      }
      const billId = randomUUID();
      const bill = (await c.query(`INSERT INTO purchase_bills(id,po_id,supplier_id,receipt_id,bill_no,bill_date,amount_paise,notes,created_by)
        VALUES($1,$2,$3,$4,$5,$6,$7,$8,$9) RETURNING grn_no`, [billId, id, po.supplier_id, receiptId, billNo, billDate, amount, notes, a.id])).rows[0];
      for (const l of lines) {
        await c.query('INSERT INTO purchase_bill_lines(bill_id,book_id,billed_qty,received_qty,damaged_qty,unit_cost_paise,note) VALUES($1,$2,$3,$4,$5,$6,$7)',
          [billId, l.book, l.billed, l.good, l.damaged, l.cost, l.note]);
      }
      const open = (await c.query('SELECT 1 FROM purchase_order_lines WHERE po_id=$1 AND quantity>0 AND received_qty<quantity', [id])).rowCount;
      const status = open ? 'receiving' : 'received';
      await c.query('UPDATE purchase_orders SET status=$2, updated_at=now() WHERE id=$1', [id, status]);
      const mismatches = lines.filter((l: any) => l.billed !== l.good || l.damaged > 0).length;
      return { id: rid, poId: id, billId, grnLabel: grnNo(bill.grn_no), status, amountPaise: amount, computedPaise: computed, unitsAdded: good.reduce((s: number, l: any) => s + l.good, 0), mismatches };
    });
  }

  // ---------- Payments ----------

  /** Money paid to a supplier, optionally against one bill. More than is due needs advance: true. */
  @Post('supplier-payments')
  async pay(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    buyer(a);
    const sid = uuid(b.supplierId), billId = b.billId ? uuid(b.billId) : null;
    const amount = paise(b.amountPaise);
    if (amount <= 0) throw new BadRequestException('Amount must be more than zero');
    const paidOn = optDay(b.paidOn);
    if (!paidOn) throw new BadRequestException('Payment date is needed');
    if (!METHODS.includes(b.method)) throw new BadRequestException('Pick how it was paid');
    const reference = optText(b.reference, 80), notes = optText(b.notes, 1000);
    if (['bank_transfer', 'upi', 'cheque'].includes(b.method) && !reference) throw new BadRequestException('Type the UTR / cheque number');
    return operation(a, b, 'supplierPay', async (c, rid) => {
      await c.query('SELECT id FROM suppliers WHERE id=$1 FOR UPDATE', [sid]);
      const s = (await c.query(`SELECT s.*, ${MONEY} FROM suppliers s WHERE s.id=$1`, [sid])).rows[0];
      if (!s) throw new BadRequestException('Unknown supplier');
      const due = num(s.billed_paise) - num(s.paid_paise);
      if (billId) {
        const bill = await billBelongs(c, billId, sid);
        if (amount > bill.due && b.advance !== true) throw new ConflictException(`Bill ${bill.bill_no} has only ₹${(bill.due / 100).toFixed(2)} due`);
      } else if (amount > due && b.advance !== true) {
        throw new ConflictException(`Only ₹${(Math.max(due, 0) / 100).toFixed(2)} is due to ${s.name}. Record it as an advance?`);
      }
      const pid = randomUUID();
      await insertPayment(c, { id: pid, supplierId: sid, billId, amount, paidOn, method: b.method, reference, notes, source: 'manual', by: a.id });
      return { id: rid, paymentId: pid, duePaise: due - amount };
    });
  }

  /** Cancel a wrongly typed payment (it stays in the list, crossed out). */
  @Post('supplier-payments/void')
  async voidPayment(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    buyer(a);
    const pid = uuid(b.paymentId), reason = optText(b.reason, 500);
    if (!reason) throw new BadRequestException('Say why the payment is cancelled');
    return operation(a, b, 'supplierPayVoid', async (c, rid) => {
      const r = await c.query('UPDATE supplier_payments SET voided_at=now(), voided_by=$2, void_reason=$3 WHERE id=$1 AND voided_at IS NULL', [pid, a.id, reason]);
      if (!r.rowCount) throw new ConflictException('Unknown or already cancelled payment');
      return { id: rid, paymentId: pid };
    });
  }

  /** Payments to all suppliers, newest first. */
  @Get('supplier-payments')
  async payments(@Headers('authorization') h: string) {
    const a = await auth(h);
    viewer(a);
    return (await pool.query(`SELECT sp.*, sp.paid_on::text AS paid_on, s.name AS supplier_name, pb.bill_no, st.username AS created_by_name
      FROM supplier_payments sp JOIN suppliers s ON s.id=sp.supplier_id LEFT JOIN purchase_bills pb ON pb.id=sp.bill_id LEFT JOIN staff st ON st.id=sp.created_by
      ORDER BY sp.paid_on DESC, sp.created_at DESC LIMIT 500`)).rows.map((p: any) => ({ ...p, amount_paise: num(p.amount_paise) }));
  }

  // ---------- RazorpayX payouts ----------

  /** RazorpayX webhook (payout.processed / reversed / failed). Signed with RAZORPAYX_WEBHOOK_SECRET (or the Razorpay one). */
  @Post('webhooks/razorpayx')
  async payoutWebhook(@Req() req: RawBodyRequest<any>, @Headers('x-razorpay-signature') sig: string, @Body() b: any) {
    if (!verifyPayoutSignature(req.rawBody, sig)) throw new UnauthorizedException('Bad signature');
    const event = String(b?.event || '');
    if (!event.startsWith('payout.')) return { ok: true, ignored: event || null };
    return { ok: true, ...(await recordPayout(event, b?.payload?.payout?.entity)) };
  }

  @Get('bank-payouts')
  async payouts(@Headers('authorization') h: string) {
    const a = await auth(h);
    viewer(a);
    return (await pool.query(`SELECT bp.*, sp.supplier_id, s.name AS supplier_name FROM bank_payouts bp
      LEFT JOIN supplier_payments sp ON sp.id=bp.payment_id LEFT JOIN suppliers s ON s.id=sp.supplier_id
      ORDER BY (bp.payment_id IS NULL AND bp.status='processed' AND NOT bp.ignored) DESC, bp.received_at DESC LIMIT 300`)).rows.map((p: any) => ({ ...p, amount_paise: num(p.amount_paise) }));
  }

  /** Link a processed payout that did not name a supplier, or mark it as not for a supplier (ignore). */
  @Post('bank-payouts/match')
  async matchPayout(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    buyer(a);
    const payoutId = str(b.payoutId, 80);
    const ignore = b.ignore === true;
    const sid = ignore ? null : uuid(b.supplierId);
    const billId = !ignore && b.billId ? uuid(b.billId) : null;
    return operation(a, b, 'payoutMatch', async (c, rid) => {
      const p = (await c.query('SELECT * FROM bank_payouts WHERE payout_id=$1 FOR UPDATE', [payoutId])).rows[0];
      if (!p) throw new NotFoundException('Unknown payout');
      if (p.payment_id) throw new ConflictException('This payout is already linked');
      if (ignore) {
        await c.query('UPDATE bank_payouts SET ignored=true, updated_at=now() WHERE payout_id=$1', [payoutId]);
        return { id: rid, ignored: true };
      }
      if (p.status !== 'processed') throw new ConflictException('Only a completed payout can be linked');
      if (!(await c.query('SELECT 1 FROM suppliers WHERE id=$1', [sid])).rowCount) throw new BadRequestException('Unknown supplier');
      if (billId) await billBelongs(c, billId, sid!);
      const pid = randomUUID();
      await insertPayment(c, { id: pid, supplierId: sid!, billId, amount: num(p.amount_paise), paidOn: new Date(p.received_at).toLocaleDateString('en-CA', { timeZone: 'Asia/Kolkata' }),
        method: 'razorpayx', reference: p.utr || payoutId, notes: `RazorpayX payout ${payoutId}`, source: 'razorpayx', by: a.id });
      await c.query('UPDATE bank_payouts SET payment_id=$2, ignored=false, updated_at=now() WHERE payout_id=$1', [payoutId, pid]);
      return { id: rid, paymentId: pid };
    });
  }
}
