-- Additive schema; existing SKU and inventory API remain compatible during staging.
CREATE TABLE product_categories(id uuid PRIMARY KEY DEFAULT gen_random_uuid(), name text UNIQUE NOT NULL);
CREATE TABLE languages(id uuid PRIMARY KEY DEFAULT gen_random_uuid(), name text UNIQUE NOT NULL);
CREATE TABLE products(id uuid PRIMARY KEY DEFAULT gen_random_uuid(), title text NOT NULL, category_id uuid REFERENCES product_categories(id), active boolean NOT NULL DEFAULT true);
ALTER TABLE books ADD COLUMN product_id uuid REFERENCES products(id), ADD COLUMN language_id uuid REFERENCES languages(id), ADD COLUMN edition text;
CREATE TABLE product_barcodes(barcode text PRIMARY KEY, book_id uuid NOT NULL REFERENCES books(id));
CREATE TABLE product_aliases(source text NOT NULL, alias text NOT NULL, book_id uuid NOT NULL REFERENCES books(id), PRIMARY KEY(source,alias));
CREATE TABLE price_lists(id uuid PRIMARY KEY DEFAULT gen_random_uuid(), name text UNIQUE NOT NULL, active boolean NOT NULL DEFAULT false);
INSERT INTO price_lists(name,active) VALUES ('STANDARD',true),('OFFER',false);
CREATE TABLE product_prices(id uuid PRIMARY KEY DEFAULT gen_random_uuid(), price_list_id uuid NOT NULL REFERENCES price_lists(id), book_id uuid NOT NULL REFERENCES books(id), price_paise integer NOT NULL CHECK(price_paise>=0), effective_from date NOT NULL, UNIQUE(price_list_id,book_id,effective_from));
ALTER TABLE staff ADD COLUMN display_name text, ADD COLUMN employee_code text UNIQUE;
CREATE TABLE payment_qr_codes(id uuid PRIMARY KEY DEFAULT gen_random_uuid(), provider text NOT NULL DEFAULT 'PhonePe', qr_identifier text NOT NULL, location_id uuid REFERENCES locations(id), purpose text NOT NULL, upi_id text, active_from timestamptz NOT NULL DEFAULT now(), active_until timestamptz, CHECK(active_until IS NULL OR active_until>active_from), UNIQUE(provider,qr_identifier));
CREATE TABLE shift_templates(id uuid PRIMARY KEY DEFAULT gen_random_uuid(), location_id uuid NOT NULL REFERENCES locations(id), name text NOT NULL, start_time time NOT NULL, end_time time NOT NULL, active boolean NOT NULL DEFAULT true, CHECK(start_time<>end_time), UNIQUE(location_id,name));
CREATE TABLE incentive_rules(id uuid PRIMARY KEY DEFAULT gen_random_uuid(), rate_bps integer NOT NULL CHECK(rate_bps BETWEEN 0 AND 10000), effective_from date UNIQUE NOT NULL, created_by uuid NOT NULL REFERENCES staff(id));
CREATE TABLE shifts(id uuid PRIMARY KEY DEFAULT gen_random_uuid(), location_id uuid NOT NULL REFERENCES locations(id), template_id uuid REFERENCES shift_templates(id), business_date date NOT NULL, starts_at timestamptz NOT NULL, ends_at timestamptz NOT NULL, status text NOT NULL DEFAULT 'scheduled' CHECK(status IN ('scheduled','open','closed','cancelled')), opened_at timestamptz, closed_at timestamptz, incentive_rule_id uuid REFERENCES incentive_rules(id), rate_bps integer CHECK(rate_bps BETWEEN 0 AND 10000), CHECK(ends_at>starts_at), UNIQUE(id,location_id));
CREATE UNIQUE INDEX one_open_shift_per_stall ON shifts(location_id) WHERE status='open';
CREATE TABLE shift_members(shift_id uuid NOT NULL REFERENCES shifts(id), staff_id uuid NOT NULL REFERENCES staff(id), PRIMARY KEY(shift_id,staff_id));
CREATE FUNCTION guard_shift_members() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE sid uuid; st text; loc uuid;
BEGIN
 IF TG_OP='UPDATE' THEN RAISE EXCEPTION 'Replace scheduled membership using delete and insert'; END IF;
 IF TG_OP='DELETE' THEN sid:=OLD.shift_id; ELSE sid:=NEW.shift_id; END IF;
 SELECT status,location_id INTO st,loc FROM shifts WHERE id=sid FOR UPDATE;
 IF st IS DISTINCT FROM 'scheduled' THEN RAISE EXCEPTION 'Shift membership is locked'; END IF;
 IF TG_OP='DELETE' THEN RETURN OLD; END IF;
 IF NOT EXISTS(SELECT 1 FROM staff_locations sl JOIN staff s ON s.id=sl.staff_id WHERE sl.location_id=loc AND sl.staff_id=NEW.staff_id AND s.active AND s.role IN ('seller','stall_manager')) THEN RAISE EXCEPTION 'Worker not assigned to stall'; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER shift_members_guard BEFORE INSERT OR UPDATE OR DELETE ON shift_members FOR EACH ROW EXECUTE FUNCTION guard_shift_members();
CREATE FUNCTION guard_shift_status() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='INSERT' THEN
  IF NEW.status<>'scheduled' THEN RAISE EXCEPTION 'Create scheduled shift first'; END IF;
  RETURN NEW;
 END IF;
 IF OLD.status IN ('closed','cancelled') THEN RAISE EXCEPTION 'Finalized shift is immutable'; END IF;
 IF OLD.status='open' AND (NEW.status NOT IN ('open','closed') OR NEW.location_id<>OLD.location_id OR NEW.business_date<>OLD.business_date OR NEW.starts_at<>OLD.starts_at OR NEW.ends_at<>OLD.ends_at OR NEW.rate_bps IS DISTINCT FROM OLD.rate_bps OR NEW.incentive_rule_id IS DISTINCT FROM OLD.incentive_rule_id) THEN RAISE EXCEPTION 'Open shift configuration is locked'; END IF;
 IF OLD.status='scheduled' AND NEW.status='closed' THEN RAISE EXCEPTION 'Open shift first'; END IF;
 IF NEW.status='open' AND OLD.status='scheduled' THEN
  IF NOT EXISTS(SELECT 1 FROM shift_members WHERE shift_id=NEW.id) THEN RAISE EXCEPTION 'Shift requires workers'; END IF;
  IF NEW.incentive_rule_id IS NULL OR NEW.rate_bps IS NULL OR NOT EXISTS(SELECT 1 FROM incentive_rules WHERE id=NEW.incentive_rule_id AND rate_bps=NEW.rate_bps AND effective_from<=NEW.business_date) THEN RAISE EXCEPTION 'Valid incentive rate required'; END IF;
  NEW.opened_at:=now();
 END IF;
 IF NEW.status='closed' THEN NEW.closed_at:=now(); END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER shift_status_guard BEFORE INSERT OR UPDATE ON shifts FOR EACH ROW EXECUTE FUNCTION guard_shift_status();
-- Nullable until the shift-aware API replaces the legacy sale endpoint.
ALTER TABLE sales ADD COLUMN shift_id uuid, ADD FOREIGN KEY(shift_id,location_id) REFERENCES shifts(id,location_id);
CREATE TABLE sale_payments(id uuid PRIMARY KEY DEFAULT gen_random_uuid(), sale_id uuid NOT NULL REFERENCES sales(id), method text NOT NULL CHECK(method IN ('cash','upi')), amount_paise bigint NOT NULL CHECK(amount_paise>0), qr_code_id uuid REFERENCES payment_qr_codes(id), CHECK((method='cash' AND qr_code_id IS NULL) OR (method='upi' AND qr_code_id IS NOT NULL)));
CREATE TABLE shift_closings(shift_id uuid PRIMARY KEY REFERENCES shifts(id), expected_cash_paise bigint NOT NULL CHECK(expected_cash_paise>=0), expected_upi_paise bigint NOT NULL CHECK(expected_upi_paise>=0), counted_cash_paise bigint NOT NULL CHECK(counted_cash_paise>=0), declared_upi_paise bigint NOT NULL CHECK(declared_upi_paise>=0), closed_by uuid NOT NULL REFERENCES staff(id), closed_at timestamptz NOT NULL DEFAULT now(), notes text);
CREATE TABLE incentive_allocations(shift_id uuid NOT NULL, staff_id uuid NOT NULL, sales_credit_paise bigint NOT NULL CHECK(sales_credit_paise>=0), incentive_paise bigint NOT NULL CHECK(incentive_paise>=0), approved_by uuid REFERENCES staff(id), approved_at timestamptz, PRIMARY KEY(shift_id,staff_id), FOREIGN KEY(shift_id,staff_id) REFERENCES shift_members(shift_id,staff_id), CHECK((approved_by IS NULL)=(approved_at IS NULL)));
CREATE TABLE daily_closings(location_id uuid NOT NULL REFERENCES locations(id), business_date date NOT NULL, closed_by uuid NOT NULL REFERENCES staff(id), closed_at timestamptz NOT NULL DEFAULT now(), notes text, PRIMARY KEY(location_id,business_date));
CREATE TABLE import_batches(id uuid PRIMARY KEY DEFAULT gen_random_uuid(), source_name text NOT NULL, source_sha256 text NOT NULL, kind text NOT NULL, status text NOT NULL DEFAULT 'draft' CHECK(status IN ('draft','validated','approved','applied','rejected')), created_by uuid NOT NULL REFERENCES staff(id), created_at timestamptz NOT NULL DEFAULT now(), UNIQUE(source_sha256,kind));
CREATE TABLE import_rows(batch_id uuid NOT NULL REFERENCES import_batches(id), row_number integer NOT NULL CHECK(row_number>0), raw_data jsonb NOT NULL, normalized_data jsonb, error_message text, PRIMARY KEY(batch_id,row_number));
CREATE INDEX shifts_location_date_idx ON shifts(location_id,business_date);
CREATE INDEX sales_shift_idx ON sales(shift_id);
CREATE INDEX sale_payments_sale_idx ON sale_payments(sale_id);
