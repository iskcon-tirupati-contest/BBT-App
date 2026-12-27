-- App notifications: the list behind the bell, and the phones that also get them through Firebase.

CREATE TABLE notifications (
  id bigserial PRIMARY KEY,
  staff_id uuid NOT NULL REFERENCES staff(id) ON DELETE CASCADE,
  kind text NOT NULL,                       -- messages of one kind that wait together are sent as one
  title text NOT NULL,
  body text NOT NULL,
  target text NOT NULL,                     -- the screen the app opens
  ref uuid,                                 -- the shift, for shift changes
  once text,                                -- a reminder is given only once per person
  created_at timestamptz NOT NULL DEFAULT now(),
  read_at timestamptz,
  pushed_at timestamptz,                    -- null = still to be sent to the phone
  push_tries integer NOT NULL DEFAULT 0,
  UNIQUE (staff_id, once)
);
CREATE INDEX notifications_staff ON notifications(staff_id, id DESC);
CREATE INDEX notifications_unsent ON notifications(id) WHERE pushed_at IS NULL;

-- A phone belongs to a login: logging out or an ended session stops its notifications.
CREATE TABLE push_devices (
  token text PRIMARY KEY,
  session_hash text NOT NULL REFERENCES sessions(token_hash) ON DELETE CASCADE,
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX push_devices_session ON push_devices(session_hash);

GRANT SELECT, INSERT, UPDATE, DELETE ON notifications, push_devices TO bbt_app_user;
GRANT USAGE, SELECT ON SEQUENCE notifications_id_seq TO bbt_app_user;
