-- Phase 30: minimum and maximum price per title, free offers paid from the difference, donation, customer on the bill.
--
-- books.price_paise / product_prices stay the MINIMUM (normal) price. max_price_paise is the optional maximum price.
-- When a customer pays the maximum, the extra (max - min) can be given back as free offer items; what is left is a donation.
ALTER TABLE books ADD COLUMN max_price_paise integer CHECK (max_price_paise IS NULL OR max_price_paise > 0);
-- Shown first under "Available offers" in checkout (posters, magazines).
ALTER TABLE books ADD COLUMN offer_item boolean NOT NULL DEFAULT false;

-- price_paise stays the price actually charged; base_price_paise is the minimum price at that time (NULL = same).
ALTER TABLE sale_lines ADD COLUMN base_price_paise integer CHECK (base_price_paise IS NULL OR base_price_paise >= 0);

ALTER TABLE sales ADD COLUMN offer_pool_paise integer NOT NULL DEFAULT 0 CHECK (offer_pool_paise >= 0);
ALTER TABLE sales ADD COLUMN offer_value_paise integer NOT NULL DEFAULT 0 CHECK (offer_value_paise >= 0);
ALTER TABLE sales ADD COLUMN donation_paise integer NOT NULL DEFAULT 0 CHECK (donation_paise >= 0);
ALTER TABLE sales ADD COLUMN customer_name text;
ALTER TABLE sales ADD COLUMN customer_phone text;

-- Items given free with a sale. price_paise is their normal price (what they used up of the offer amount).
CREATE TABLE sale_offer_lines (
  sale_id uuid NOT NULL REFERENCES sales(id),
  book_id uuid NOT NULL REFERENCES books(id),
  quantity integer NOT NULL CHECK (quantity > 0),
  price_paise integer NOT NULL CHECK (price_paise > 0),
  title_snapshot text NOT NULL,
  PRIMARY KEY (sale_id, book_id)
);

ALTER TABLE razorpay_orders ADD COLUMN offers jsonb NOT NULL DEFAULT '[]';
ALTER TABLE razorpay_orders ADD COLUMN customer_name text;
ALTER TABLE razorpay_orders ADD COLUMN customer_phone text;

-- The view's column list is frozen at creation: recreate it so it has the new sales columns.
DROP VIEW IF EXISTS live_sales;
CREATE VIEW live_sales AS SELECT * FROM sales WHERE voided_at IS NULL;

-- The two default offer items. They need stock at the stall like any other title.
INSERT INTO books(sku, title, language, price_paise, offer_item) VALUES
  ('OFFER-POSTER', 'Poster', 'English', 500, true),
  ('OFFER-BTG', 'Back to Godhead magazine', 'English', 5000, true)
ON CONFLICT (sku) DO NOTHING;

GRANT SELECT ON live_sales TO bbt_app_user;
GRANT SELECT, INSERT, UPDATE, DELETE ON sale_offer_lines TO bbt_app_user;
