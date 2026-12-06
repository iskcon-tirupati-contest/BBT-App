-- Phase 10-13: mixed (cash + UPI) payment, receipt numbers, part returns, offline-sale timestamps, list indexes.

-- Mixed payment: one sale, a cash row and a UPI row in sale_payments.
DO $$ DECLARE n text; BEGIN
  FOR n IN SELECT conname FROM pg_constraint WHERE conrelid='sales'::regclass AND contype='c' AND pg_get_constraintdef(oid) LIKE '%payment_method%' LOOP
    EXECUTE format('ALTER TABLE sales DROP CONSTRAINT %I', n);
  END LOOP;
END $$;
ALTER TABLE sales ADD CONSTRAINT sales_payment_method_check CHECK (payment_method IN ('cash','upi','mixed'));

-- Razorpay QR for the UPI part of a mixed sale: the cash part is recorded when the QR is paid.
ALTER TABLE razorpay_orders ADD COLUMN cash_paise bigint NOT NULL DEFAULT 0 CHECK (cash_paise >= 0);

-- Receipt numbers: short, increasing, printed on the receipt and searchable by the stall manager.
CREATE SEQUENCE sale_receipt_seq;
ALTER TABLE sales ADD COLUMN receipt_no bigint;
UPDATE sales s SET receipt_no = r.n FROM (SELECT id, row_number() OVER (ORDER BY created_at, id) AS n FROM sales) r WHERE r.id = s.id;
SELECT setval('sale_receipt_seq', COALESCE((SELECT max(receipt_no) FROM sales), 0) + 1, false);
ALTER TABLE sales ALTER COLUMN receipt_no SET DEFAULT nextval('sale_receipt_seq');
ALTER TABLE sales ALTER COLUMN receipt_no SET NOT NULL;
CREATE UNIQUE INDEX sales_receipt_no_idx ON sales(receipt_no);

-- Offline sales: when the phone actually rang the sale (server time stays in created_at).
ALTER TABLE sales ADD COLUMN client_created_at timestamptz;

-- Part returns. The refund comes out of the open shift where the return is taken, so closed shifts never change:
-- that shift's expected cash/UPI and its sales credit are reduced by the refund.
CREATE TABLE sale_returns(
  id uuid PRIMARY KEY,
  sale_id uuid NOT NULL REFERENCES sales(id),
  location_id uuid NOT NULL REFERENCES locations(id),
  shift_id uuid NOT NULL REFERENCES shifts(id),
  refund_method text NOT NULL CHECK (refund_method IN ('cash','upi')),
  refund_paise bigint NOT NULL CHECK (refund_paise > 0),
  reason text NOT NULL,
  created_by uuid NOT NULL REFERENCES staff(id),
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE sale_return_lines(
  return_id uuid NOT NULL REFERENCES sale_returns(id),
  book_id uuid NOT NULL REFERENCES books(id),
  quantity integer NOT NULL CHECK (quantity > 0),
  price_paise integer NOT NULL CHECK (price_paise >= 0),
  PRIMARY KEY (return_id, book_id)
);
ALTER TABLE inventory_movements DROP CONSTRAINT inventory_movements_kind_check;
ALTER TABLE inventory_movements ADD CONSTRAINT inventory_movements_kind_check
  CHECK (kind IN ('receipt','dispatch','transfer_receipt','sale','return','adjustment','transit_restore','count','sale_void','sale_return'));
CREATE INDEX sale_returns_sale_idx ON sale_returns(sale_id);
CREATE INDEX sale_returns_shift_idx ON sale_returns(shift_id);
CREATE INDEX sale_returns_location_created_idx ON sale_returns(location_id, created_at);

-- Faster lists as data grows.
CREATE INDEX IF NOT EXISTS sales_seller_created_idx ON sales(seller_id, created_at DESC);
CREATE INDEX IF NOT EXISTS sales_created_idx ON sales(created_at DESC);
CREATE INDEX IF NOT EXISTS inventory_movements_location_book_idx ON inventory_movements(location_id, book_id);

GRANT SELECT, INSERT, UPDATE, DELETE ON sale_returns, sale_return_lines TO bbt_app_user;
GRANT USAGE, SELECT ON SEQUENCE sale_receipt_seq TO bbt_app_user;
