-- Phase 28b: purchasing fitted to real supplier bills (upgrades 018).
--   Suppliers: GST state / PAN, MSME, LUT, website, group, bank branch, what they supply, payment terms,
--   usual delivery days and special columns from their bills.
--   Order and bill lines: a catalogue book OR another item typed by name (pamphlets, bags, hooks…) with unit,
--   HSN and GST rate. Other items never enter book stock.
--   Bills: tax invoice / bill of supply / invoice, IGST or CGST + SGST, freight, round off, transport (LR),
--   e-way bill, IRN, due date, checked-in date, extra columns. A bill may have no order ("direct": old bills,
--   small buys), with or without adding books to stock.
--   Delivery days per supplier are learned from these dates for automatic order suggestions later.

-- ---------- Suppliers ----------
ALTER TABLE suppliers
  ADD COLUMN group_name text,
  ADD COLUMN website text,
  ADD COLUMN pan text,
  ADD COLUMN state_code text,
  ADD COLUMN state_name text,
  ADD COLUMN msme_no text,
  ADD COLUMN lut_no text,
  ADD COLUMN bank_branch text,
  ADD COLUMN supplies text NOT NULL DEFAULT 'books' CHECK (supplies IN ('books','other','both')),
  ADD COLUMN payment_terms_days integer NOT NULL DEFAULT 0 CHECK (payment_terms_days BETWEEN 0 AND 365),
  ADD COLUMN lead_time_days integer CHECK (lead_time_days BETWEEN 0 AND 365),
  ADD COLUMN extra jsonb NOT NULL DEFAULT '[]';
UPDATE suppliers SET state_code = substr(upper(gstin), 1, 2), pan = substr(upper(gstin), 3, 10)
  WHERE gstin ~* '^\d{2}[A-Z]{5}\d{4}[A-Z][1-9A-Z]Z[0-9A-Z]$';

-- ---------- Order lines: books or other items ----------
ALTER TABLE purchase_order_lines DROP CONSTRAINT purchase_order_lines_pkey;
ALTER TABLE purchase_order_lines
  ADD COLUMN id bigserial PRIMARY KEY,
  ALTER COLUMN book_id DROP NOT NULL,
  ADD COLUMN item_name text,
  ADD COLUMN uom text NOT NULL DEFAULT 'Nos',
  ADD COLUMN hsn text,
  ADD COLUMN tax_rate_bps integer NOT NULL DEFAULT 0 CHECK (tax_rate_bps BETWEEN 0 AND 10000),
  ADD CONSTRAINT purchase_order_lines_what_chk CHECK (book_id IS NOT NULL OR item_name IS NOT NULL);
CREATE UNIQUE INDEX purchase_order_lines_book_uq ON purchase_order_lines(po_id, book_id) WHERE book_id IS NOT NULL;
CREATE UNIQUE INDEX purchase_order_lines_item_uq ON purchase_order_lines(po_id, lower(item_name)) WHERE book_id IS NULL;

-- ---------- Bills ----------
ALTER TABLE purchase_bills
  ALTER COLUMN po_id DROP NOT NULL,
  ADD COLUMN kind text NOT NULL DEFAULT 'order' CHECK (kind IN ('order','direct')),
  ADD COLUMN location_id uuid REFERENCES locations(id),
  ADD COLUMN add_to_stock boolean NOT NULL DEFAULT true,
  ADD COLUMN invoice_type text NOT NULL DEFAULT 'tax_invoice' CHECK (invoice_type IN ('tax_invoice','bill_of_supply','invoice')),
  ADD COLUMN received_on date,
  ADD COLUMN due_date date,
  ADD COLUMN supplier_ref text,
  ADD COLUMN irn text,
  ADD COLUMN eway_bill_no text,
  ADD COLUMN transporter text,
  ADD COLUMN lr_no text,
  ADD COLUMN lr_date date,
  ADD COLUMN freight_terms text CHECK (freight_terms IN ('paid','to_pay')),
  ADD COLUMN goods_paise bigint NOT NULL DEFAULT 0,
  ADD COLUMN igst_paise bigint NOT NULL DEFAULT 0,
  ADD COLUMN cgst_paise bigint NOT NULL DEFAULT 0,
  ADD COLUMN sgst_paise bigint NOT NULL DEFAULT 0,
  ADD COLUMN freight_paise bigint NOT NULL DEFAULT 0,
  ADD COLUMN other_paise bigint NOT NULL DEFAULT 0,
  ADD COLUMN round_off_paise integer NOT NULL DEFAULT 0 CHECK (round_off_paise BETWEEN -10000 AND 10000),
  ADD COLUMN extra jsonb NOT NULL DEFAULT '[]',
  ADD CONSTRAINT purchase_bills_order_chk CHECK (kind = 'direct' OR po_id IS NOT NULL);
-- Bills saved before this change: checked in on the day they were entered, goods = bill amount, godown of the order.
UPDATE purchase_bills pb SET received_on = (pb.created_at AT TIME ZONE 'Asia/Kolkata')::date, due_date = pb.bill_date,
  goods_paise = pb.amount_paise, location_id = (SELECT po.location_id FROM purchase_orders po WHERE po.id = pb.po_id);
ALTER TABLE purchase_bills ALTER COLUMN received_on SET NOT NULL;
CREATE INDEX purchase_bills_po_idx ON purchase_bills(po_id);

ALTER TABLE purchase_bill_lines DROP CONSTRAINT purchase_bill_lines_pkey;
ALTER TABLE purchase_bill_lines
  ADD COLUMN id bigserial PRIMARY KEY,
  ALTER COLUMN book_id DROP NOT NULL,
  ADD COLUMN item_name text,
  ADD COLUMN uom text NOT NULL DEFAULT 'Nos',
  ADD COLUMN hsn text,
  ADD COLUMN supplier_code text,
  ADD COLUMN tax_rate_bps integer NOT NULL DEFAULT 0 CHECK (tax_rate_bps BETWEEN 0 AND 10000),
  ADD CONSTRAINT purchase_bill_lines_what_chk CHECK (book_id IS NOT NULL OR item_name IS NOT NULL);
CREATE INDEX purchase_bill_lines_bill_idx ON purchase_bill_lines(bill_id);

-- Editing an order replaces its lines (018 forgot DELETE); new id sequences.
GRANT DELETE ON purchase_order_lines TO bbt_app_user;
GRANT USAGE, SELECT ON SEQUENCE purchase_order_lines_id_seq, purchase_bill_lines_id_seq TO bbt_app_user;
