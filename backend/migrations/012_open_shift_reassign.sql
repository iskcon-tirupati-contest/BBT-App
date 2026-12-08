-- Allow emergency reassignment while a shift is open (not only scheduled).
-- Closed/cancelled shifts stay locked.

CREATE OR REPLACE FUNCTION guard_shift_members() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE sid uuid; st text; loc uuid;
BEGIN
 IF TG_OP='UPDATE' THEN RAISE EXCEPTION 'Replace membership using delete and insert'; END IF;
 IF TG_OP='DELETE' THEN sid:=OLD.shift_id; ELSE sid:=NEW.shift_id; END IF;
 SELECT status,location_id INTO st,loc FROM shifts WHERE id=sid FOR UPDATE;
 IF st IS NULL OR st NOT IN ('scheduled','open') THEN RAISE EXCEPTION 'Shift membership is locked'; END IF;
 IF TG_OP='DELETE' THEN RETURN OLD; END IF;
 IF NOT EXISTS(
   SELECT 1 FROM staff_locations sl
   JOIN staff s ON s.id=sl.staff_id
   WHERE sl.location_id=loc AND sl.staff_id=NEW.staff_id AND s.active AND s.role IN ('seller','stall_manager')
 ) THEN RAISE EXCEPTION 'Worker not assigned to stall'; END IF;
 RETURN NEW;
END $$;

CREATE OR REPLACE FUNCTION guard_member_rate() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN
  IF EXISTS(SELECT 1 FROM shifts WHERE id=OLD.shift_id AND status IN ('scheduled','open') FOR UPDATE) THEN
   RETURN OLD;
  END IF;
  RAISE EXCEPTION 'Rate snapshot is immutable';
 END IF;
 IF TG_OP='UPDATE' THEN RAISE EXCEPTION 'Rate snapshot is immutable'; END IF;
 IF NOT EXISTS(SELECT 1 FROM shifts WHERE id=NEW.shift_id AND status IN ('scheduled','open') FOR UPDATE) THEN
  RAISE EXCEPTION 'Shift rate is locked';
 END IF;
 RETURN NEW;
END $$;
