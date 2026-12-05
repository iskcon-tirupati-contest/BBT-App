-- Phase 4: barcode scanning and Razorpay dynamic UPI QR payments.

-- Barcodes (EAN-13 / ISBN / own labels) mapped to books. Seeded from books.isbn.
CREATE TABLE book_barcodes(
  code text PRIMARY KEY CHECK (code ~ '^[0-9A-Z]{4,64}$'),
  book_id uuid NOT NULL REFERENCES books(id),
  created_by uuid REFERENCES staff(id),
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX book_barcodes_book_idx ON book_barcodes(book_id);
INSERT INTO book_barcodes(code, book_id)
  SELECT DISTINCT ON (code) code, id FROM (
    SELECT upper(regexp_replace(isbn, '[^0-9A-Za-z]', '', 'g')) AS code, id FROM books WHERE isbn IS NOT NULL
  ) x WHERE code ~ '^[0-9A-Z]{4,64}$' ORDER BY code, id
  ON CONFLICT DO NOTHING;

-- A UPI payment is either a fixed stall QR (qr_code_id) or a Razorpay payment (razorpay_payment_id).
ALTER TABLE sale_payments ADD COLUMN razorpay_payment_id text UNIQUE;
DO $$ DECLARE n text; BEGIN
  FOR n IN SELECT conname FROM pg_constraint WHERE conrelid='sale_payments'::regclass AND contype='c' AND pg_get_constraintdef(oid) LIKE '%qr_code_id%' LOOP
    EXECUTE format('ALTER TABLE sale_payments DROP CONSTRAINT %I', n);
  END LOOP;
END $$;
ALTER TABLE sale_payments ADD CONSTRAINT sale_payments_method_source CHECK (
  (method='cash' AND qr_code_id IS NULL AND razorpay_payment_id IS NULL) OR
  (method='upi' AND ((qr_code_id IS NOT NULL) <> (razorpay_payment_id IS NOT NULL))));

-- Cart waiting for a Razorpay QR payment. The sale (same id) is created only once payment is confirmed.
CREATE TABLE razorpay_orders(
  id uuid PRIMARY KEY,
  location_id uuid NOT NULL REFERENCES locations(id),
  shift_id uuid NOT NULL REFERENCES shifts(id),
  seller_id uuid NOT NULL REFERENCES staff(id),
  lines jsonb NOT NULL,
  amount_paise bigint NOT NULL CHECK (amount_paise > 0),
  status text NOT NULL DEFAULT 'pending' CHECK (status IN ('pending','paid','cancelled','expired','needs_review')),
  qr_id text UNIQUE,
  qr_image_url text,
  expires_at timestamptz NOT NULL,
  checked_at timestamptz,
  razorpay_payment_id text UNIQUE,
  paid_amount_paise bigint,
  sale_id uuid REFERENCES sales(id),
  review_reason text,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX razorpay_orders_pending_idx ON razorpay_orders(shift_id) WHERE status = 'pending';
CREATE INDEX razorpay_orders_review_idx ON razorpay_orders(created_at) WHERE status = 'needs_review';

GRANT SELECT, INSERT, UPDATE, DELETE ON book_barcodes, razorpay_orders TO bbt_app_user;
