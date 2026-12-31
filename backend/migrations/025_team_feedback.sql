-- Team feedback of 30 Dec: stall stock by the admin with history, managers' access, time extensions, alerts that stay on.

-- Full access: works like a super admin until this is switched off again (the person keeps their own role).
ALTER TABLE staff ADD COLUMN full_access boolean NOT NULL DEFAULT false;
-- allocation_manager sees the staff list and puts people on stalls, nothing else.
ALTER TABLE staff DROP CONSTRAINT IF EXISTS staff_role_check;
ALTER TABLE staff ADD CONSTRAINT staff_role_check
  CHECK (role IN ('super_admin','godown_manager','stall_manager','allocation_manager','seller','auditor','bbt_admin'));

-- A fresh login by WhatsApp code lets a person set a password without knowing the old one.
ALTER TABLE sessions ADD COLUMN code_login_at timestamptz;

-- Every change of a quantity keeps what it was and what it became, and the other place when books moved between two.
ALTER TABLE stock_adjustments ADD COLUMN counterpart_id uuid REFERENCES locations(id);
ALTER TABLE stock_adjustment_lines ADD COLUMN from_qty integer, ADD COLUMN to_qty integer;
CREATE INDEX stock_adjustments_location ON stock_adjustments(location_id, created_at DESC);

-- A worker asks for more time on a shift; the admin approves it.
CREATE TABLE shift_extensions (
  id uuid PRIMARY KEY,
  shift_id uuid NOT NULL,
  staff_id uuid NOT NULL,
  minutes integer NOT NULL CHECK (minutes BETWEEN 5 AND 720),
  reason text,
  status text NOT NULL DEFAULT 'pending' CHECK (status IN ('pending','approved','declined')),
  requested_at timestamptz NOT NULL DEFAULT now(),
  decided_by uuid REFERENCES staff(id),
  decided_at timestamptz,
  note text,
  FOREIGN KEY (shift_id, staff_id) REFERENCES shift_members(shift_id, staff_id) ON DELETE CASCADE,
  CHECK ((status = 'pending') = (decided_at IS NULL))
);
CREATE UNIQUE INDEX shift_extensions_one_pending ON shift_extensions(shift_id, staff_id) WHERE status = 'pending';
CREATE INDEX shift_extensions_staff ON shift_extensions(staff_id);

-- A phone belongs to the person, not to one 12-hour login: alerts stopped as soon as the login ran out.
ALTER TABLE push_devices ADD COLUMN staff_id uuid REFERENCES staff(id) ON DELETE CASCADE;
UPDATE push_devices d SET staff_id = s.staff_id FROM sessions s WHERE s.token_hash = d.session_hash;
DELETE FROM push_devices WHERE staff_id IS NULL;
ALTER TABLE push_devices ALTER COLUMN staff_id SET NOT NULL;
ALTER TABLE push_devices DROP CONSTRAINT IF EXISTS push_devices_session_hash_fkey;
CREATE INDEX push_devices_staff ON push_devices(staff_id);

GRANT SELECT, INSERT, UPDATE, DELETE ON shift_extensions TO bbt_app_user;
