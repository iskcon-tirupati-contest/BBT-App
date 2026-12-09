-- Per-person shift attendance: each member opens (check-in) and closes (check-out) their own shift with a live
-- camera photo and GPS. Server time is the only clock that counts. Stalls can be pinned to a GPS point + radius.

ALTER TABLE locations
  ADD COLUMN latitude double precision CHECK (latitude IS NULL OR (latitude BETWEEN -90 AND 90)),
  ADD COLUMN longitude double precision CHECK (longitude IS NULL OR (longitude BETWEEN -180 AND 180)),
  ADD COLUMN geofence_m integer NOT NULL DEFAULT 150 CHECK (geofence_m BETWEEN 20 AND 5000);

CREATE TABLE shift_attendance (
  shift_id uuid NOT NULL,
  staff_id uuid NOT NULL,
  checkin_at timestamptz NOT NULL DEFAULT now(),
  checkin_photo uuid NOT NULL,
  checkin_lat double precision NOT NULL,
  checkin_lng double precision NOT NULL,
  checkin_accuracy_m real,
  checkin_distance_m real,            -- NULL when the stall has no GPS pin yet
  checkin_device_time timestamptz,    -- phone clock, kept only to spot tampering
  checkout_at timestamptz,
  checkout_photo uuid,
  checkout_lat double precision,
  checkout_lng double precision,
  checkout_accuracy_m real,
  checkout_distance_m real,
  checkout_device_time timestamptz,
  checkout_by uuid REFERENCES staff(id), -- someone else (manager force-close) when not the worker
  auto_closed boolean NOT NULL DEFAULT false, -- not closed by 23:59 IST: counted absent
  PRIMARY KEY (shift_id, staff_id),
  FOREIGN KEY (shift_id, staff_id) REFERENCES shift_members(shift_id, staff_id),
  CHECK (NOT auto_closed OR checkout_photo IS NULL)
);
CREATE INDEX shift_attendance_staff_idx ON shift_attendance(staff_id, checkin_at);

-- Auto-closed shifts have no person who closed them.
ALTER TABLE shift_closings ALTER COLUMN closed_by DROP NOT NULL;
ALTER TABLE shift_closings ADD COLUMN auto_closed boolean NOT NULL DEFAULT false;

GRANT SELECT, INSERT, UPDATE, DELETE ON shift_attendance TO bbt_app_user;
