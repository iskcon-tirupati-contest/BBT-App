-- Phase 25: online book shop (public website). Same books, prices and stock as the stalls.
-- Orders ship from one fulfilment location (SHOP_LOCATION_ID, default: the first active godown).
-- Stock leaves that location only when Razorpay confirms payment; a paid order that cannot be
-- filled becomes 'needs_review' for an admin instead of being lost.

-- System actor for ledger rows written by the website. Inactive, so it can never sign in.
INSERT INTO staff(username, password_hash, role, active)
  VALUES ('online_shop', 'disabled', 'auditor', false) ON CONFLICT (username) DO NOTHING;

ALTER TABLE inventory_movements DROP CONSTRAINT inventory_movements_kind_check;
ALTER TABLE inventory_movements ADD CONSTRAINT inventory_movements_kind_check
  CHECK (kind IN ('receipt','dispatch','transfer_receipt','sale','return','adjustment','transit_restore','count','sale_void','sale_return','online_sale','online_cancel'));

CREATE SEQUENCE IF NOT EXISTS shop_order_no_seq START 1001;

CREATE TABLE shop_orders (
  id uuid PRIMARY KEY,
  order_no text UNIQUE NOT NULL DEFAULT ('BBT' || nextval('shop_order_no_seq')),
  request_id uuid UNIQUE NOT NULL,
  status text NOT NULL DEFAULT 'pending_payment'
    CHECK (status IN ('pending_payment','paid','packed','shipped','delivered','cancelled','expired','needs_review')),
  customer_name text NOT NULL,
  phone text NOT NULL CHECK (phone ~ '^[6-9][0-9]{9}$'),
  email text,
  address_line1 text NOT NULL,
  address_line2 text,
  city text NOT NULL,
  state text NOT NULL,
  pincode text NOT NULL CHECK (pincode ~ '^[1-9][0-9]{5}$'),
  customer_note text,
  location_id uuid NOT NULL REFERENCES locations(id),
  subtotal_paise bigint NOT NULL CHECK (subtotal_paise > 0),
  shipping_paise bigint NOT NULL CHECK (shipping_paise >= 0),
  total_paise bigint NOT NULL CHECK (total_paise > 0),
  razorpay_order_id text UNIQUE,
  razorpay_payment_id text UNIQUE,
  paid_amount_paise bigint,
  paid_at timestamptz,
  courier text,
  tracking_no text,
  shipped_at timestamptz,
  delivered_at timestamptz,
  cancelled_at timestamptz,
  stock_taken boolean NOT NULL DEFAULT false,
  refund_due boolean NOT NULL DEFAULT false,
  review_reason text,
  admin_note text,
  updated_by uuid REFERENCES staff(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX shop_orders_status_idx ON shop_orders(status, created_at DESC);
CREATE INDEX shop_orders_phone_idx ON shop_orders(phone);

CREATE TABLE shop_order_lines (
  order_id uuid NOT NULL REFERENCES shop_orders(id),
  book_id uuid NOT NULL REFERENCES books(id),
  quantity integer NOT NULL CHECK (quantity > 0 AND quantity <= 50),
  price_paise integer NOT NULL CHECK (price_paise > 0),
  title_snapshot text NOT NULL,
  PRIMARY KEY (order_id, book_id)
);

-- Titles the admin wants on the home page, plus a short description for the book page.
ALTER TABLE books ADD COLUMN IF NOT EXISTS shop_featured boolean NOT NULL DEFAULT false;
ALTER TABLE books ADD COLUMN IF NOT EXISTS description text;

GRANT SELECT, INSERT, UPDATE ON shop_orders, shop_order_lines TO bbt_app_user;
GRANT USAGE, SELECT ON SEQUENCE shop_order_no_seq TO bbt_app_user;
