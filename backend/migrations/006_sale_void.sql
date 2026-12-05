-- Phase 3: void a sale while its shift is still open (wrong book, wrong payment, customer changed mind).
-- A voided sale stays on record for audit; stock comes back via 'sale_void' movements.
-- Every money/book total reads live_sales so voided sales never count toward cash, incentives or reports.
ALTER TABLE sales
  ADD COLUMN voided_at timestamptz,
  ADD COLUMN voided_by uuid REFERENCES staff(id),
  ADD COLUMN void_reason text,
  ADD CONSTRAINT sales_void_consistent CHECK ((voided_at IS NULL) = (voided_by IS NULL) AND (voided_at IS NULL) = (void_reason IS NULL));

CREATE VIEW live_sales AS SELECT * FROM sales WHERE voided_at IS NULL;

CREATE INDEX sales_location_created_idx ON sales(location_id, created_at);

GRANT SELECT ON live_sales TO bbt_app_user;
