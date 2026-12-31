// Purchasing: suppliers, purchase orders with super-admin approval, receiving goods with the supplier's bill
// (GST, freight, transport details), bills without an order, and paying suppliers (typed in, or reported by
// RazorpayX payout webhooks).
//
//   Roles: BBT admin (bbt_admin) and super admin buy, receive and pay; only the super admin approves orders;
//   the auditor can look at everything.
//   Order life: draft → pending (waiting for approval) → approved | rejected → receiving → received | closed,
//   or cancelled before anything arrives. Rejected orders can be edited (back to draft) and sent again.
//   Lines: a catalogue book, or another item typed by name (pamphlets, bags…) which never enters book stock.
//   Money: due = bills − payments (cancelled payments do not count). Stock: only good copies of books enter the godown.
//   Delivery days are learned per supplier from the bills (approval → checked in; dispatch → checked in).
import { Body, Controller, Get, Post, Headers, Param, Query, Req, BadRequestException, ConflictException, ForbiddenException, NotFoundException, UnauthorizedException } from '@nestjs/common';
import type { RawBodyRequest } from '@nestjs/common';
import { createHmac, randomUUID, timingSafeEqual } from 'node:crypto';
import { pool, uuid, str, qty, auth, operation, move, num } from './core';
import { orderDecided, orderSubmitted } from './notifications';
import type { Actor, PoolClient } from './core';

const BUYERS = ['super_admin', 'bbt_admin'];
const VIEWERS = [...BUYERS, 'auditor'];
const METHODS = ['bank_transfer', 'upi', 'cheque', 'cash', 'razorpayx'];
const INVOICE_TYPES = ['tax_invoice', 'bill_of_supply', 'invoice'];
const MAX_LINES = 500;
const IST_TODAY = `(now() AT TIME ZONE 'Asia/Kolkata')::date`;
/** Our own GST state (ISKCON Tirupati, Andhra Pradesh = 37): same state → CGST + SGST, other states → IGST. */
const OUR_STATE = process.env.BBT_GST_STATE_CODE || '37';

/** GST state codes → names (first two digits of a GSTIN). */
const GST_STATES: Record<string, string> = {
  '01': 'Jammu and Kashmir', '02': 'Himachal Pradesh', '03': 'Punjab', '04': 'Chandigarh', '05': 'Uttarakhand', '06': 'Haryana',
  '07': 'Delhi', '08': 'Rajasthan', '09': 'Uttar Pradesh', '10': 'Bihar', '11': 'Sikkim', '12': 'Arunachal Pradesh', '13': 'Nagaland',
  '14': 'Manipur', '15': 'Mizoram', '16': 'Tripura', '17': 'Meghalaya', '18': 'Assam', '19': 'West Bengal', '20': 'Jharkhand',
  '21': 'Odisha', '22': 'Chhattisgarh', '23': 'Madhya Pradesh', '24': 'Gujarat', '26': 'Dadra and Nagar Haveli and Daman and Diu',
  '27': 'Maharashtra', '29': 'Karnataka', '30': 'Goa', '31': 'Lakshadweep', '32': 'Kerala', '33': 'Tamil Nadu', '34': 'Puducherry',
  '35': 'Andaman and Nicobar Islands', '36': 'Telangana', '37': 'Andhra Pradesh', '38': 'Ladakh', '97': 'Other Territory',
};
const GSTIN_RE = /^\d{2}[A-Z]{5}\d{4}[A-Z][1-9A-Z]Z[0-9A-Z]$/;
const PAN_RE = /^[A-Z]{5}\d{4}[A-Z]$/;
const IFSC_RE = /^[A-Za-z]{4}0[A-Za-z0-9]{6}$/;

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
function optPaise(v: any, name: string): number { return v === undefined || v === null || v === '' ? 0 : paise(v, name); }
/** GST rate in basis points (18% = 1800). */
function bps(v: any): number {
  if (v === undefined || v === null || v === '') return 0;
  if (!Number.isInteger(v) || v < 0 || v > 10000) throw new BadRequestException('Invalid GST rate');
  return v;
}
function optDays(v: any, name: string): number | null {
  if (v === undefined || v === null || v === '') return null;
  if (!Number.isInteger(v) || v < 0 || v > 365) throw new BadRequestException(`Invalid ${name}`);
  return v;
}
/** Special columns from a supplier's bill: [{label, value}], at most 30. */
function extraList(v: any): { label: string; value: string }[] {
  if (v === undefined || v === null) return [];
  if (!Array.isArray(v) || v.length > 30) throw new BadRequestException('Too many extra details');
  return v.map((x: any) => ({ label: optText(x?.label, 60) || '', value: optText(x?.value, 300) || '' })).filter(x => x.label && x.value);
}
const istToday = () => new Date().toLocaleDateString('en-CA', { timeZone: 'Asia/Kolkata' });
const addDays = (day: string, n: number) => { const d = new Date(day + 'T00:00:00Z'); d.setUTCDate(d.getUTCDate() + n); return d.toISOString().slice(0, 10); };
export const poNo = (n: any) => 'PO-' + String(num(n)).padStart(4, '0');
export const grnNo = (n: any) => 'GRN-' + String(num(n)).padStart(4, '0');

/** What a line is: a catalogue book, or an item typed by name. `key` matches order lines to bill lines. */
function lineIdentity(x: any) {
  const book = x?.bookId ? uuid(x.bookId) : null;
  const item = book ? null : optText(x?.itemName, 200);
  if (!book && !item) throw new BadRequestException('Each line needs a book or an item name');
  return { book, item, key: book ? 'b:' + book : 'i:' + item!.toLowerCase(), uom: optText(x?.uom, 20) || 'Nos', hsn: optText(x?.hsn, 20), tax: bps(x?.taxRateBps) };
}
function noDuplicates(lines: { key: string }[]) {
  if (new Set(lines.map(l => l.key)).size !== lines.length) throw new BadRequestException('A book or item is listed twice');
}

// Text columns of a supplier: [body key, column, max length].
const SUPPLIER_FIELDS: [string, string, number][] = [
  ['groupName', 'group_name', 160], ['contactPerson', 'contact_person', 120], ['phone', 'phone', 60], ['email', 'email', 160],
  ['website', 'website', 200], ['address', 'address', 1000], ['gstin', 'gstin', 20], ['pan', 'pan', 12], ['msmeNo', 'msme_no', 60],
  ['lutNo', 'lut_no', 60], ['bankAccountName', 'bank_account_name', 160], ['bankAccountNumber', 'bank_account_number', 40],
  ['bankIfsc', 'bank_ifsc', 20], ['bankName', 'bank_name', 160], ['bankBranch', 'bank_branch', 160], ['upiId', 'upi_id', 100], ['notes', 'notes', 2000],
];

/** Money and delivery days per supplier. */
const MONEY = `
  coalesce((SELECT sum(amount_paise) FROM purchase_bills pb WHERE pb.supplier_id=s.id),0)::bigint AS billed_paise,
  coalesce((SELECT sum(amount_paise) FROM supplier_payments sp WHERE sp.supplier_id=s.id AND sp.voided_at IS NULL),0)::bigint AS paid_paise,
  coalesce((SELECT sum(round(l.quantity::numeric*l.unit_cost_paise*(10000+l.tax_rate_bps)/10000)) FROM purchase_orders po JOIN purchase_order_lines l ON l.po_id=po.id
     WHERE po.supplier_id=s.id AND po.status IN ('pending','approved','receiving')),0)::bigint AS open_order_paise,
  coalesce((SELECT sum(greatest(pb.amount_paise - coalesce((SELECT sum(amount_paise) FROM supplier_payments sp WHERE sp.bill_id=pb.id AND sp.voided_at IS NULL),0),0))
     FROM purchase_bills pb WHERE pb.supplier_id=s.id AND pb.due_date < ${IST_TODAY}),0)::bigint AS overdue_paise,
  (SELECT count(*) FROM purchase_orders po WHERE po.supplier_id=s.id AND po.status IN ('draft','pending','approved','receiving'))::int AS open_orders,
  (SELECT count(*) FROM supplier_books sb WHERE sb.supplier_id=s.id)::int AS book_count,
  (SELECT count(*) FROM purchase_bills pb WHERE pb.supplier_id=s.id)::int AS deliveries,
  (SELECT round(avg(greatest(pb.received_on - (po.decided_at AT TIME ZONE 'Asia/Kolkata')::date, 0)))::int FROM purchase_bills pb
     JOIN purchase_orders po ON po.id=pb.po_id WHERE pb.supplier_id=s.id AND po.decided_at IS NOT NULL) AS learned_lead_days,
  (SELECT round(avg(greatest(pb.received_on - coalesce(pb.lr_date, pb.bill_date), 0)))::int FROM purchase_bills pb WHERE pb.supplier_id=s.id) AS transit_days`;

function money(r: any) {
  const billed = num(r.billed_paise), paid = num(r.paid_paise);
  // Days to plan with: learned from real orders first, then the typed estimate, then the transit time seen on bills.
  const plan = r.learned_lead_days ?? r.lead_time_days ?? r.transit_days ?? null;
  return { ...r, billed_paise: billed, paid_paise: paid, due_paise: billed - paid, open_order_paise: num(r.open_order_paise), overdue_paise: num(r.overdue_paise), plan_lead_days: plan };
}

const ORDER_TOTAL = `round(x.quantity::numeric*x.unit_cost_paise*(10000+x.tax_rate_bps)/10000)`;
const PO_LIST = `SELECT po.id, po.po_no, po.status, po.supplier_id, s.name AS supplier_name, po.location_id, l.name AS location_name,
    po.expected_date::text AS expected_date, po.notes, po.created_at, po.submitted_at, po.decided_at, po.decision_note,
    cb.username AS created_by_name, db.username AS decided_by_name,
    (SELECT count(*) FROM purchase_order_lines x WHERE x.po_id=po.id AND x.quantity>0)::int AS line_count,
    (SELECT coalesce(sum(quantity),0) FROM purchase_order_lines x WHERE x.po_id=po.id)::int AS ordered_qty,
    (SELECT coalesce(sum(received_qty),0) FROM purchase_order_lines x WHERE x.po_id=po.id)::int AS received_qty,
    (SELECT coalesce(sum(quantity::bigint*unit_cost_paise),0) FROM purchase_order_lines x WHERE x.po_id=po.id)::bigint AS goods_paise,
    (SELECT coalesce(sum(${ORDER_TOTAL}),0) FROM purchase_order_lines x WHERE x.po_id=po.id)::bigint AS total_paise
  FROM purchase_orders po JOIN suppliers s ON s.id=po.supplier_id JOIN locations l ON l.id=po.location_id
  JOIN staff cb ON cb.id=po.created_by LEFT JOIN staff db ON db.id=po.decided_by`;

const poView = (r: any) => ({ ...r, po_label: poNo(r.po_no), goods_paise: num(r.goods_paise), total_paise: num(r.total_paise) });

const BILL_LINES = `coalesce((SELECT json_agg(json_build_object('bookId',x.book_id,'itemName',x.item_name,'title',coalesce(bk.title,x.item_name),
    'sku',bk.sku,'language',bk.language,'uom',x.uom,'hsn',x.hsn,'supplierCode',x.supplier_code,'taxRateBps',x.tax_rate_bps,
    'billedQty',x.billed_qty,'receivedQty',x.received_qty,'damagedQty',x.damaged_qty,'unitCostPaise',x.unit_cost_paise,'note',x.note) ORDER BY x.id)
  FROM purchase_bill_lines x LEFT JOIN books bk ON bk.id=x.book_id WHERE x.bill_id=pb.id),'[]') AS lines`;
const billSelect = (withLines: boolean) => `SELECT pb.*, pb.bill_date::text AS bill_date, pb.received_on::text AS received_on,
    pb.due_date::text AS due_date, pb.lr_date::text AS lr_date, po.po_no, st.username AS created_by_name, l.name AS location_name,
    coalesce((SELECT sum(amount_paise) FROM supplier_payments sp WHERE sp.bill_id=pb.id AND sp.voided_at IS NULL),0)::bigint AS paid_paise
    ${withLines ? ',' + BILL_LINES : ''}
  FROM purchase_bills pb LEFT JOIN purchase_orders po ON po.id=pb.po_id JOIN staff st ON st.id=pb.created_by LEFT JOIN locations l ON l.id=pb.location_id`;
function billView(b: any) {
  const amount = num(b.amount_paise), paid = num(b.paid_paise), due = amount - paid;
  const out: any = { ...b, amount_paise: amount, paid_paise: paid, due_paise: due, grn_label: grnNo(b.grn_no), po_label: b.po_no ? poNo(b.po_no) : null,
    overdue: due > 0 && !!b.due_date && b.due_date < istToday() };
  for (const k of ['goods_paise', 'igst_paise', 'cgst_paise', 'sgst_paise', 'freight_paise', 'other_paise']) out[k] = num(b[k]);
  return out;
}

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

/** Writes a supplier payment (amount checks happen in the callers). */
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

// ---------- Bills (with or without an order) ----------

type BillLine = ReturnType<typeof lineIdentity> & { billed: number; good: number; damaged: number; note: string | null; cost: number | null; code: string | null };

/** The header of a supplier bill as typed from the paper. */
function parseBillHeader(b: any) {
  const billNo = str(b.billNo, 60);
  const billDate = optDay(b.billDate);
  if (!billDate) throw new BadRequestException('Bill date is needed');
  const today = istToday();
  const receivedOn = optDay(b.receivedOn) || today;
  if (receivedOn > today) throw new BadRequestException('Checked-in date cannot be in the future');
  const invoiceType = b.invoiceType === undefined || b.invoiceType === null ? 'tax_invoice' : b.invoiceType;
  if (!INVOICE_TYPES.includes(invoiceType)) throw new BadRequestException('Pick the bill type');
  const freightTerms = b.freightTerms === undefined || b.freightTerms === null || b.freightTerms === '' ? null : b.freightTerms;
  if (freightTerms !== null && !['paid', 'to_pay'].includes(freightTerms)) throw new BadRequestException('Freight must be paid or to pay');
  const roundOff = b.roundOffPaise === undefined || b.roundOffPaise === null || b.roundOffPaise === '' ? 0 : b.roundOffPaise;
  if (!Number.isInteger(roundOff) || roundOff < -10000 || roundOff > 10000) throw new BadRequestException('Round off must be within ±₹100');
  return {
    billNo, billDate, receivedOn, invoiceType, freightTerms, roundOff,
    dueDate: optDay(b.dueDate), supplierRef: optText(b.supplierRef, 80), irn: optText(b.irn, 100), eway: optText(b.ewayBillNo, 40),
    transporter: optText(b.transporter, 80), lrNo: optText(b.lrNo, 60), lrDate: optDay(b.lrDate),
    freight: optPaise(b.freightPaise, 'freight'), other: optPaise(b.otherPaise, 'other charges'),
    amount: b.amountPaise === undefined || b.amountPaise === null || b.amountPaise === '' ? null : paise(b.amountPaise, 'bill amount'),
    extra: extraList(b.extra), notes: optText(b.notes),
  };
}

function parseBillLines(raw: any): BillLine[] {
  if (!Array.isArray(raw) || !raw.length || raw.length > MAX_LINES) throw new BadRequestException('Add the books or items that arrived');
  const lines = raw.map((x: any) => ({
    ...lineIdentity(x), billed: count(x?.billedQty, 'billed count'), good: count(x?.receivedQty, 'received count'),
    damaged: count(x?.damagedQty, 'damaged count'), note: optText(x?.note, 300), code: optText(x?.supplierCode, 60),
    cost: x?.unitCostPaise === undefined || x?.unitCostPaise === null ? null : paise(x.unitCostPaise, 'cost'),
  })).filter((l: BillLine) => l.billed + l.good + l.damaged > 0);
  if (!lines.length) throw new BadRequestException('Every count is zero');
  noDuplicates(lines);
  return lines;
}

/**
 * Saves one bill and its delivery. With an order (po): lines are matched to the order (extra titles get a
 * quantity-0 line) and what arrived is added to it. Good copies of books go into stock when addToStock.
 * GST: tax invoices only, per line rate; IGST for other states, CGST + SGST for ours.
 */
async function writeBill(c: PoolClient, a: Actor, o: { supplier: any; po: any | null; locationId: string | null; addToStock: boolean; h: ReturnType<typeof parseBillHeader>; lines: BillLine[] }) {
  const { supplier, po, h, lines } = o;
  if ((await c.query('SELECT 1 FROM purchase_bills WHERE supplier_id=$1 AND lower(bill_no)=lower($2)', [supplier.id, h.billNo])).rowCount)
    throw new ConflictException(`Bill ${h.billNo} from ${supplier.name} is already entered`);
  let goods = 0, tax = 0;
  for (const l of lines) {
    if (l.book && !(await c.query('SELECT 1 FROM books WHERE id=$1', [l.book])).rowCount) throw new BadRequestException('Unknown book');
    let known: number | null = null;
    if (po) {
      const pl = (await c.query(l.book
        ? 'SELECT id, unit_cost_paise, tax_rate_bps FROM purchase_order_lines WHERE po_id=$1 AND book_id=$2 FOR UPDATE'
        : 'SELECT id, unit_cost_paise, tax_rate_bps FROM purchase_order_lines WHERE po_id=$1 AND book_id IS NULL AND lower(item_name)=lower($2) FOR UPDATE',
        [po.id, l.book ?? l.item])).rows[0];
      if (pl) known = pl.unit_cost_paise;
      if (l.cost === null && known === null && l.book) known = (await c.query('SELECT cost_paise FROM supplier_books WHERE supplier_id=$1 AND book_id=$2', [supplier.id, l.book])).rows[0]?.cost_paise ?? null;
      l.cost = l.cost ?? known ?? 0;
      if (!pl) await c.query('INSERT INTO purchase_order_lines(po_id,book_id,item_name,uom,hsn,tax_rate_bps,quantity,unit_cost_paise) VALUES($1,$2,$3,$4,$5,$6,0,$7)',
        [po.id, l.book, l.item, l.uom, l.hsn, l.tax, l.cost]);
      await c.query(`UPDATE purchase_order_lines SET received_qty=received_qty+$2, damaged_qty=damaged_qty+$3
        WHERE po_id=$1 AND ${l.book ? 'book_id=$4' : 'book_id IS NULL AND lower(item_name)=lower($4)'}`, [po.id, l.good, l.damaged, l.book ?? l.item]);
    } else {
      if (l.cost === null && l.book) known = (await c.query('SELECT cost_paise FROM supplier_books WHERE supplier_id=$1 AND book_id=$2', [supplier.id, l.book])).rows[0]?.cost_paise ?? null;
      l.cost = l.cost ?? known ?? 0;
    }
    const lineGoods = l.billed * l.cost;
    goods += lineGoods;
    if (h.invoiceType === 'tax_invoice') tax += Math.round(lineGoods * l.tax / 10000);
    // Remember the book, its latest cost and the supplier's own code on the supplier's list.
    if (l.book) await c.query(`INSERT INTO supplier_books(supplier_id,book_id,cost_paise,supplier_code) VALUES($1,$2,$3,$4)
      ON CONFLICT (supplier_id,book_id) DO UPDATE SET cost_paise=EXCLUDED.cost_paise, supplier_code=coalesce(EXCLUDED.supplier_code,supplier_books.supplier_code)`,
      [supplier.id, l.book, l.cost, l.code]);
  }
  const interState = !supplier.state_code || supplier.state_code !== OUR_STATE;
  const igst = interState ? tax : 0, cgst = interState ? 0 : Math.floor(tax / 2), sgst = interState ? 0 : tax - Math.floor(tax / 2);
  const computed = goods + tax + h.freight + h.other + h.roundOff;
  const amount = h.amount ?? Math.max(computed, 0);
  const dueDate = h.dueDate ?? addDays(h.billDate, supplier.payment_terms_days || 0);

  const stockLines = o.addToStock ? lines.filter(l => l.book && l.good > 0) : [];
  let receiptId: string | null = null;
  if (stockLines.length) {
    if (!o.locationId) throw new BadRequestException('Pick the godown the books went to');
    receiptId = randomUUID();
    const ref = po ? poNo(po.po_no) : 'Direct bill';
    await c.query('INSERT INTO goods_receipts(id,location_id,supplier,invoice_ref,notes,created_by) VALUES($1,$2,$3,$4,$5,$6)',
      [receiptId, o.locationId, supplier.name.slice(0, 200), h.billNo, `${ref}${h.notes ? ' · ' + h.notes : ''}`.slice(0, 2000), a.id]);
    for (const l of stockLines) {
      await c.query('INSERT INTO goods_receipt_lines(receipt_id,book_id,quantity) VALUES($1,$2,$3)', [receiptId, l.book, l.good]);
      await move(c, a, o.locationId, l.book!, l.good, 'receipt', receiptId);
    }
  }
  const billId = randomUUID();
  const bill = (await c.query(`INSERT INTO purchase_bills(id,kind,po_id,supplier_id,location_id,add_to_stock,receipt_id,invoice_type,bill_no,bill_date,received_on,due_date,
      supplier_ref,irn,eway_bill_no,transporter,lr_no,lr_date,freight_terms,goods_paise,igst_paise,cgst_paise,sgst_paise,freight_paise,other_paise,round_off_paise,
      amount_paise,extra,notes,created_by)
    VALUES($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14,$15,$16,$17,$18,$19,$20,$21,$22,$23,$24,$25,$26,$27,$28,$29,$30) RETURNING grn_no`,
    [billId, po ? 'order' : 'direct', po?.id ?? null, supplier.id, o.locationId, o.addToStock, receiptId, h.invoiceType, h.billNo, h.billDate, h.receivedOn, dueDate,
      h.supplierRef, h.irn, h.eway, h.transporter, h.lrNo, h.lrDate, h.freightTerms, goods, igst, cgst, sgst, h.freight, h.other, h.roundOff,
      amount, JSON.stringify(h.extra), h.notes, a.id])).rows[0];
  for (const l of lines) {
    await c.query(`INSERT INTO purchase_bill_lines(bill_id,book_id,item_name,uom,hsn,supplier_code,tax_rate_bps,billed_qty,received_qty,damaged_qty,unit_cost_paise,note)
      VALUES($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12)`, [billId, l.book, l.item, l.uom, l.hsn, l.code, l.tax, l.billed, l.good, l.damaged, l.cost, l.note]);
  }
  return {
    billId, grnLabel: grnNo(bill.grn_no), amountPaise: amount, computedPaise: computed, goodsPaise: goods, taxPaise: tax, dueDate,
    unitsAdded: stockLines.reduce((s, l) => s + l.good, 0), mismatches: lines.filter(l => l.billed !== l.good || l.damaged > 0).length,
  };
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
        await insertPayment(c, { id: pid, supplierId: s.id, billId, amount: num(e.amount), paidOn: istToday(),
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
    const r = (await pool.query(`WITH bills AS (
          SELECT pb.amount_paise, pb.due_date, pb.amount_paise - coalesce((SELECT sum(amount_paise) FROM supplier_payments sp WHERE sp.bill_id=pb.id AND sp.voided_at IS NULL),0) AS left_paise
          FROM purchase_bills pb)
      SELECT
        (SELECT count(*) FROM purchase_orders WHERE status='draft')::int AS drafts,
        (SELECT count(*) FROM purchase_orders WHERE status='pending')::int AS pending_approval,
        (SELECT count(*) FROM purchase_orders WHERE status='rejected')::int AS rejected,
        (SELECT count(*) FROM purchase_orders WHERE status IN ('approved','receiving'))::int AS to_receive,
        (SELECT count(*) FROM suppliers WHERE active)::int AS suppliers,
        coalesce((SELECT sum(amount_paise) FROM purchase_bills),0)::bigint AS billed_paise,
        coalesce((SELECT sum(amount_paise) FROM supplier_payments WHERE voided_at IS NULL),0)::bigint AS paid_paise,
        (SELECT count(*) FROM bills WHERE left_paise > 0)::int AS unpaid_bills,
        (SELECT count(*) FROM bills WHERE left_paise > 0 AND due_date < ${IST_TODAY})::int AS overdue_bills,
        coalesce((SELECT sum(left_paise) FROM bills WHERE left_paise > 0 AND due_date < ${IST_TODAY}),0)::bigint AS overdue_paise,
        (SELECT count(*) FROM bank_payouts WHERE status='processed' AND payment_id IS NULL AND NOT ignored)::int AS payouts_to_match`)).rows[0];
    return { ...r, billed_paise: num(r.billed_paise), paid_paise: num(r.paid_paise), due_paise: num(r.billed_paise) - num(r.paid_paise), overdue_paise: num(r.overdue_paise) };
  }

  // ---------- Suppliers ----------

  /** Names only, to suggest while typing (goods receipt, imports). No contact, bank or tax details. */
  @Get('suppliers/names')
  async supplierNames(@Headers('authorization') h: string) {
    const a = await auth(h);
    if (![...VIEWERS, 'godown_manager'].includes(a.role)) throw new ForbiddenException();
    return (await pool.query(`SELECT name FROM (SELECT name FROM suppliers WHERE active UNION SELECT DISTINCT trim(supplier) FROM goods_receipts WHERE trim(coalesce(supplier,''))<>'') x ORDER BY lower(name) LIMIT 1000`)).rows.map((r: any) => r.name);
  }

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
    const bills = (await pool.query(billSelect(false) + ' WHERE pb.supplier_id=$1 ORDER BY pb.bill_date DESC, pb.created_at DESC LIMIT 300', [id])).rows.map(billView);
    const payments = (await pool.query(`SELECT sp.*, sp.paid_on::text AS paid_on, pb.bill_no, st.username AS created_by_name
      FROM supplier_payments sp LEFT JOIN purchase_bills pb ON pb.id=sp.bill_id LEFT JOIN staff st ON st.id=sp.created_by
      WHERE sp.supplier_id=$1 ORDER BY sp.paid_on DESC, sp.created_at DESC LIMIT 300`, [id])).rows.map((p: any) => ({ ...p, amount_paise: num(p.amount_paise) }));
    return { supplier: money(s), books, orders, bills, payments };
  }

  /**
   * Add (no id) or edit a supplier. Name must be unique; everything else is optional. A GSTIN fills in the
   * state (for IGST vs CGST + SGST) and the PAN.
   */
  @Post('suppliers/save')
  async saveSupplier(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    buyer(a);
    const id = b.id ? uuid(b.id) : null;
    const name = str(b.name, 160);
    const vals: Record<string, string | null> = {};
    for (const [k, col, max] of SUPPLIER_FIELDS) vals[col] = optText(b[k], max);
    if (vals.gstin) {
      vals.gstin = vals.gstin.toUpperCase().replace(/\s/g, '');
      if (!GSTIN_RE.test(vals.gstin)) throw new BadRequestException('GSTIN looks wrong (15 characters, like 37AAATI0017P2ZL)');
      vals.pan = vals.pan || vals.gstin.slice(2, 12);
    }
    if (vals.pan) { vals.pan = vals.pan.toUpperCase(); if (!PAN_RE.test(vals.pan)) throw new BadRequestException('PAN looks wrong (like AACTS2202C)'); }
    if (vals.bank_ifsc) { vals.bank_ifsc = vals.bank_ifsc.toUpperCase(); if (!IFSC_RE.test(vals.bank_ifsc)) throw new BadRequestException('IFSC looks wrong (example: HDFC0001234)'); }
    const stateCode = vals.gstin ? vals.gstin.slice(0, 2) : (optText(b.stateCode, 2) || null);
    if (stateCode && !GST_STATES[stateCode]) throw new BadRequestException('Unknown state code');
    const stateName = stateCode ? GST_STATES[stateCode] : null;
    const supplies = b.supplies === undefined || b.supplies === null ? 'books' : b.supplies;
    if (!['books', 'other', 'both'].includes(supplies)) throw new BadRequestException('Supplies must be books, other or both');
    const terms = optDays(b.paymentTermsDays, 'payment days') ?? 0, lead = optDays(b.leadTimeDays, 'delivery days');
    const extra = JSON.stringify(extraList(b.extra));
    const active = typeof b.active === 'boolean' ? b.active : true;
    const cols = [...SUPPLIER_FIELDS.map(f => f[1]), 'state_code', 'state_name', 'supplies', 'payment_terms_days', 'lead_time_days', 'extra', 'active'];
    const values = [...SUPPLIER_FIELDS.map(f => vals[f[1]]), stateCode, stateName, supplies, terms, lead, extra, active];
    return operation(a, b, 'supplierSave', async (c, rid) => {
      const clash = (await c.query('SELECT id FROM suppliers WHERE lower(name)=lower($1) AND ($2::uuid IS NULL OR id<>$2)', [name, id])).rows[0];
      if (clash) throw new ConflictException(`A supplier named ${name} already exists`);
      if (id) {
        const sets = cols.map((col, i) => `${col}=$${i + 3}`).join(', ');
        const r = await c.query(`UPDATE suppliers SET name=$2, ${sets}, updated_at=now() WHERE id=$1 RETURNING id`, [id, name, ...values]);
        if (!r.rowCount) throw new NotFoundException('Unknown supplier');
        return { id: rid, supplierId: id };
      }
      const sid = randomUUID();
      await c.query(`INSERT INTO suppliers(id,name,${cols.join(',')},created_by) VALUES($1,$2,${cols.map((_, i) => '$' + (i + 3)).join(',')},$${cols.length + 3})`,
        [sid, name, ...values, a.id]);
      return { id: rid, supplierId: sid };
    });
  }

  /** Add books to a supplier's list (or update their cost / supplier code). */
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
    const lines = (await pool.query(`SELECT l.id, l.book_id, l.item_name, l.uom, l.hsn, l.tax_rate_bps, l.quantity, l.unit_cost_paise, l.received_qty, l.damaged_qty,
        coalesce(b.title, l.item_name) AS title, b.sku, b.language, sb.supplier_code
      FROM purchase_order_lines l LEFT JOIN books b ON b.id=l.book_id
      LEFT JOIN supplier_books sb ON sb.supplier_id=$2 AND sb.book_id=l.book_id
      WHERE l.po_id=$1 ORDER BY (l.quantity=0), (l.book_id IS NULL), coalesce(b.title, l.item_name), b.language`, [id, po.supplier_id])).rows;
    const bills = (await pool.query(billSelect(true) + ' WHERE pb.po_id=$1 ORDER BY pb.created_at', [id])).rows.map(billView);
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
    if (!Array.isArray(b.lines) || !b.lines.length || b.lines.length > MAX_LINES) throw new BadRequestException('Add at least one book or item');
    const lines = b.lines.map((x: any) => ({ ...lineIdentity(x), q: qty(x?.quantity), cost: x?.unitCostPaise === undefined || x?.unitCostPaise === null ? null : paise(x.unitCostPaise, 'cost') }));
    noDuplicates(lines);
    return operation(a, b, 'poSave', async (c, rid) => {
      await activeSupplier(c, supplierId);
      if (!(await c.query("SELECT 1 FROM locations WHERE id=$1 AND kind='godown' AND active", [locationId])).rowCount) throw new BadRequestException('Deliver to a godown');
      for (const l of lines) if (l.book && !(await c.query('SELECT 1 FROM books WHERE id=$1 AND active', [l.book])).rowCount) throw new BadRequestException('Unknown or switched-off book');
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
      // No rate given: the order takes the last known price of this supplier.
      const known = new Map<string | null, number>((await c.query('SELECT book_id, cost_paise FROM supplier_books WHERE supplier_id=$1', [supplierId])).rows.map((r: any) => [r.book_id, num(r.cost_paise)]));
      for (const l of lines) {
        await c.query('INSERT INTO purchase_order_lines(po_id,book_id,item_name,uom,hsn,tax_rate_bps,quantity,unit_cost_paise) VALUES($1,$2,$3,$4,$5,$6,$7,$8)',
          [id, l.book, l.item, l.uom, l.hsn, l.tax, l.q, l.cost ?? known.get(l.book) ?? 0]);
        // Remember the book on the supplier's list. An order without a rate never wipes the price we already know.
        if (l.book) await c.query(`INSERT INTO supplier_books(supplier_id,book_id,cost_paise) VALUES($1,$2,$3)
          ON CONFLICT (supplier_id,book_id) DO UPDATE SET cost_paise=CASE WHEN EXCLUDED.cost_paise>0 THEN EXCLUDED.cost_paise ELSE supplier_books.cost_paise END`, [supplierId, l.book, l.cost ?? 0]);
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
      if (!(await c.query('SELECT 1 FROM purchase_order_lines WHERE po_id=$1 AND quantity>0', [id])).rowCount) throw new BadRequestException('Add at least one book or item');
      await c.query(`UPDATE purchase_orders SET status='pending', submitted_by=$2, submitted_at=now(), decided_by=NULL, decided_at=NULL, decision_note=NULL, updated_at=now() WHERE id=$1`, [id, a.id]);
      await orderSubmitted(c, a.id, id);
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
      await orderDecided(c, a.id, id);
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
   * Goods arrived on an approved order, with the supplier's bill. For each line: what the bill says, how many
   * good copies were counted (books go into the order's godown) and how many were damaged (not added).
   * Books or items not on the order can be included. GST, freight and transport details come from the bill.
   */
  @Post('purchase-orders/receive')
  async receive(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    buyer(a);
    const id = uuid(b.poId);
    const head = parseBillHeader(b);
    const lines = parseBillLines(b.lines);
    return operation(a, b, 'poReceive', async (c, rid) => {
      const po = await lockPo(c, id);
      if (!['approved', 'receiving'].includes(po.status)) throw new ConflictException(po.status === 'pending' ? 'This order is not approved yet' : 'This order is not open for receiving');
      const supplier = (await c.query('SELECT * FROM suppliers WHERE id=$1', [po.supplier_id])).rows[0];
      const r = await writeBill(c, a, { supplier, po, locationId: po.location_id, addToStock: true, h: head, lines });
      const open = (await c.query('SELECT 1 FROM purchase_order_lines WHERE po_id=$1 AND quantity>0 AND received_qty<quantity', [id])).rowCount;
      const status = open ? 'receiving' : 'received';
      await c.query('UPDATE purchase_orders SET status=$2, updated_at=now() WHERE id=$1', [id, status]);
      return { id: rid, poId: id, status, ...r };
    });
  }

  // ---------- Bills without an order ----------

  /**
   * Record a supplier bill that has no order in the app: an old bill still to be paid, or a small buy.
   * Books are added to the chosen godown only when addToStock is true (not for old bills whose books are already counted).
   */
  @Post('purchase-bills/direct')
  async directBill(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    buyer(a);
    const sid = uuid(b.supplierId);
    const addToStock = b.addToStock === true;
    const locationId = b.locationId ? uuid(b.locationId) : null;
    const head = parseBillHeader(b);
    const lines = parseBillLines(b.lines);
    return operation(a, b, 'billDirect', async (c, rid) => {
      const supplier = await activeSupplier(c, sid);
      if (locationId && !(await c.query("SELECT 1 FROM locations WHERE id=$1 AND kind='godown' AND active", [locationId])).rowCount) throw new BadRequestException('Pick a godown');
      const r = await writeBill(c, a, { supplier, po: null, locationId, addToStock, h: head, lines });
      return { id: rid, ...r };
    });
  }

  /** One bill with its lines, supplier and order (for the goods received note). */
  @Get('purchase-bills/:id')
  async bill(@Headers('authorization') h: string, @Param('id') raw: string) {
    const a = await auth(h);
    viewer(a);
    const id = uuid(raw);
    const bill = (await pool.query(billSelect(true) + ' WHERE pb.id=$1', [id])).rows[0];
    if (!bill) throw new NotFoundException('Unknown bill');
    const supplier = (await pool.query('SELECT * FROM suppliers WHERE id=$1', [bill.supplier_id])).rows[0];
    const order = bill.po_id ? poView((await pool.query(PO_LIST + ' WHERE po.id=$1', [bill.po_id])).rows[0]) : null;
    return { bill: billView(bill), supplier, order };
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
