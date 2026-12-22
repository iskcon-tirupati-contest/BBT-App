-- Phase 28: buying books from suppliers.
--   Supplier (with bank details and the books they supply) → purchase order (draft → waiting for approval →
--   approved by the super admin) → goods received against the order with the supplier's bill (counts checked,
--   shortages / damage recorded, good copies added to godown stock) → payments to the supplier, typed in or
--   reported by RazorpayX payouts. Paid / due is always computed from bills and payments.

-- New role: BBT admin (purchasing). The super admin approves; the BBT admin orders, receives and pays.
ALTER TABLE staff DROP CONSTRAINT IF EXISTS staff_role_check;
ALTER TABLE staff ADD CONSTRAINT staff_role_check
  CHECK (role IN ('super_admin','godown_manager','stall_manager','seller','auditor','bbt_admin'));

CREATE TABLE suppliers (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  name text NOT NULL,
  contact_person text, phone text, email text, gstin text, address text,
  bank_account_name text, bank_account_number text, bank_ifsc text, bank_name text, upi_id text,
  notes text,
  active boolean NOT NULL DEFAULT true,
  created_by uuid NOT NULL REFERENCES staff(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX suppliers_name_uq ON suppliers (lower(name));

-- The books a supplier sells us, with their usual cost price.
CREATE TABLE supplier_books (
  supplier_id uuid NOT NULL REFERENCES suppliers(id),
  book_id uuid NOT NULL REFERENCES books(id),
  cost_paise integer NOT NULL DEFAULT 0 CHECK (cost_paise >= 0),
  supplier_code text,
  added_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (supplier_id, book_id)
);

CREATE SEQUENCE purchase_order_no_seq;
CREATE TABLE purchase_orders (
  id uuid PRIMARY KEY,
  po_no bigint UNIQUE NOT NULL DEFAULT nextval('purchase_order_no_seq'),
  supplier_id uuid NOT NULL REFERENCES suppliers(id),
  location_id uuid NOT NULL REFERENCES locations(id),         -- godown the books are delivered to
  status text NOT NULL DEFAULT 'draft'
    CHECK (status IN ('draft','pending','approved','rejected','receiving','received','closed','cancelled')),
  expected_date date,
  notes text,
  created_by uuid NOT NULL REFERENCES staff(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  submitted_by uuid REFERENCES staff(id), submitted_at timestamptz,
  decided_by uuid REFERENCES staff(id), decided_at timestamptz, decision_note text,
  closed_by uuid REFERENCES staff(id), closed_at timestamptz, close_note text
);
CREATE INDEX purchase_orders_status_idx ON purchase_orders(status, created_at DESC);
CREATE INDEX purchase_orders_supplier_idx ON purchase_orders(supplier_id, created_at DESC);

CREATE TABLE purchase_order_lines (
  po_id uuid NOT NULL REFERENCES purchase_orders(id),
  book_id uuid NOT NULL REFERENCES books(id),
  quantity integer NOT NULL CHECK (quantity >= 0),          -- 0 = not ordered but arrived (wrong / extra title)
  unit_cost_paise integer NOT NULL CHECK (unit_cost_paise >= 0),
  received_qty integer NOT NULL DEFAULT 0 CHECK (received_qty >= 0),
  damaged_qty integer NOT NULL DEFAULT 0 CHECK (damaged_qty >= 0),
  PRIMARY KEY (po_id, book_id)
);

-- One delivery with the supplier's bill (goods received note). Good copies went into stock via goods_receipts.
CREATE SEQUENCE purchase_bill_no_seq;
CREATE TABLE purchase_bills (
  id uuid PRIMARY KEY,
  grn_no bigint UNIQUE NOT NULL DEFAULT nextval('purchase_bill_no_seq'),
  po_id uuid NOT NULL REFERENCES purchase_orders(id),
  supplier_id uuid NOT NULL REFERENCES suppliers(id),
  receipt_id uuid REFERENCES goods_receipts(id),
  bill_no text NOT NULL,
  bill_date date NOT NULL,
  amount_paise bigint NOT NULL CHECK (amount_paise >= 0),   -- what the supplier's bill asks for
  notes text,
  created_by uuid NOT NULL REFERENCES staff(id),
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX purchase_bills_supplier_idx ON purchase_bills(supplier_id, created_at DESC);
CREATE UNIQUE INDEX purchase_bills_no_uq ON purchase_bills(supplier_id, lower(bill_no));

CREATE TABLE purchase_bill_lines (
  bill_id uuid NOT NULL REFERENCES purchase_bills(id),
  book_id uuid NOT NULL REFERENCES books(id),
  billed_qty integer NOT NULL CHECK (billed_qty >= 0),      -- written on the bill
  received_qty integer NOT NULL CHECK (received_qty >= 0),  -- good copies counted, added to stock
  damaged_qty integer NOT NULL DEFAULT 0 CHECK (damaged_qty >= 0),
  unit_cost_paise integer NOT NULL CHECK (unit_cost_paise >= 0),
  note text,
  PRIMARY KEY (bill_id, book_id)
);

-- Money paid to a supplier: typed by the BBT admin or created from a RazorpayX payout.
CREATE TABLE supplier_payments (
  id uuid PRIMARY KEY,
  supplier_id uuid NOT NULL REFERENCES suppliers(id),
  bill_id uuid REFERENCES purchase_bills(id),
  amount_paise bigint NOT NULL CHECK (amount_paise > 0),
  paid_on date NOT NULL,
  method text NOT NULL CHECK (method IN ('bank_transfer','upi','cheque','cash','razorpayx')),
  reference text,                                            -- UTR / cheque number
  notes text,
  source text NOT NULL DEFAULT 'manual' CHECK (source IN ('manual','razorpayx')),
  created_by uuid REFERENCES staff(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  -- A wrong entry or a reversed payout is cancelled, never deleted: it stays visible, but no longer counts.
  voided_at timestamptz,
  voided_by uuid REFERENCES staff(id),
  void_reason text
);
CREATE INDEX supplier_payments_supplier_idx ON supplier_payments(supplier_id, paid_on DESC);

-- Payouts reported by RazorpayX webhooks (money leaving the BBT account). Matched to a supplier payment
-- automatically when the payout carries notes.supplier_id, otherwise by the BBT admin.
CREATE TABLE bank_payouts (
  payout_id text PRIMARY KEY,
  amount_paise bigint NOT NULL,
  status text NOT NULL,
  utr text,
  mode text,
  purpose text,
  beneficiary text,
  notes jsonb NOT NULL DEFAULT '{}',
  payment_id uuid REFERENCES supplier_payments(id),
  ignored boolean NOT NULL DEFAULT false,
  received_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

GRANT SELECT, INSERT, UPDATE ON suppliers, purchase_orders, purchase_order_lines, purchase_bills, purchase_bill_lines,
  supplier_payments, bank_payouts TO bbt_app_user;
GRANT SELECT, INSERT, UPDATE, DELETE ON supplier_books TO bbt_app_user;
GRANT USAGE, SELECT ON SEQUENCE purchase_order_no_seq, purchase_bill_no_seq TO bbt_app_user;
