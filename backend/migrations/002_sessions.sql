CREATE TABLE sessions (token_hash text PRIMARY KEY, staff_id uuid NOT NULL REFERENCES staff(id), expires_at timestamptz NOT NULL);
CREATE INDEX sessions_staff_idx ON sessions(staff_id);
