-- Phase 17: a discount on the whole sale (amount in paise + reason). Lines keep the list price;
-- payments are for the discounted total (gross lines - discount).
ALTER TABLE sales ADD COLUMN discount_paise integer NOT NULL DEFAULT 0 CHECK (discount_paise >= 0);
ALTER TABLE sales ADD COLUMN discount_reason text;
ALTER TABLE razorpay_orders ADD COLUMN discount_paise integer NOT NULL DEFAULT 0 CHECK (discount_paise >= 0);
ALTER TABLE razorpay_orders ADD COLUMN discount_reason text;
-- live_sales was CREATE VIEW … SELECT * (006); Postgres freezes that column list, so recreate after ADD COLUMN.
DROP VIEW IF EXISTS live_sales;
CREATE VIEW live_sales AS SELECT * FROM sales WHERE voided_at IS NULL;
GRANT SELECT ON live_sales TO bbt_app_user;
