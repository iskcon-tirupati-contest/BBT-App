ALTER TABLE staff ADD COLUMN incentive_rate_bps integer CHECK(incentive_rate_bps BETWEEN 0 AND 10000);
ALTER TABLE incentive_allocations ADD COLUMN rate_bps integer CHECK(rate_bps BETWEEN 0 AND 10000);
CREATE TABLE shift_member_rates(
 shift_id uuid NOT NULL, staff_id uuid NOT NULL,
 rate_bps integer NOT NULL CHECK(rate_bps BETWEEN 0 AND 10000),
 PRIMARY KEY(shift_id,staff_id),
 FOREIGN KEY(shift_id,staff_id) REFERENCES shift_members(shift_id,staff_id)
);
CREATE FUNCTION guard_member_rate() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP <> 'INSERT' THEN RAISE EXCEPTION 'Rate snapshot is immutable'; END IF;
 IF NOT EXISTS(SELECT 1 FROM shifts WHERE id=NEW.shift_id AND status='scheduled' FOR UPDATE) THEN RAISE EXCEPTION 'Shift rate is locked'; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER member_rate_guard BEFORE INSERT OR UPDATE OR DELETE ON shift_member_rates FOR EACH ROW EXECUTE FUNCTION guard_member_rate();
GRANT SELECT, INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE shift_member_rates TO bbt_app_user;
