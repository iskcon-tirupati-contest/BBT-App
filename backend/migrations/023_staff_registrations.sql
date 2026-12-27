-- People register themselves at krishnacontest.org/staff_registration; the admin approves or declines.

-- One person per mobile number: it is also a login. (Compared by its last 10 digits.)
-- A switched-off account that shares the number of an active one gives it up; it stays readable as the other mobile.
UPDATE staff_profiles p SET alt_mobile = coalesce(nullif(p.alt_mobile,''), p.mobile), mobile = NULL
  FROM staff s WHERE s.id = p.staff_id AND NOT s.active AND length(regexp_replace(p.mobile,'\D','','g')) >= 10
  AND EXISTS (SELECT 1 FROM staff_profiles q JOIN staff t ON t.id = q.staff_id WHERE t.active
    AND right(regexp_replace(q.mobile,'\D','','g'),10) = right(regexp_replace(p.mobile,'\D','','g'),10));
CREATE UNIQUE INDEX staff_profiles_mobile_unique ON staff_profiles (right(regexp_replace(mobile,'\D','','g'),10))
  WHERE length(regexp_replace(mobile,'\D','','g')) >= 10;

-- A code sent for registering can never be used to log in, and does not disturb a login.
ALTER TABLE login_codes ADD COLUMN purpose text NOT NULL DEFAULT 'login' CHECK (purpose IN ('login','register'));

-- draft: number confirmed, form not sent yet (deleted after 2 days). Approved ones become staff and leave this table.
CREATE TABLE staff_registrations (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  mobile text NOT NULL UNIQUE,
  status text NOT NULL DEFAULT 'draft' CHECK (status IN ('draft','pending','declined')),
  token_hash text UNIQUE,
  token_expires_at timestamptz,
  full_name text,
  details jsonb,
  password_hash text,
  reason text,
  submitted_at timestamptz,
  decided_at timestamptz,
  decided_by uuid REFERENCES staff(id) ON DELETE SET NULL,
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX staff_registrations_status ON staff_registrations(status, submitted_at);

-- Files are in DOC_DIR/<id>, like staff documents, and keep their id when the person is approved.
CREATE TABLE staff_registration_documents (
  id uuid PRIMARY KEY,
  registration_id uuid NOT NULL REFERENCES staff_registrations(id) ON DELETE CASCADE,
  kind text NOT NULL,
  mime text NOT NULL,
  size_bytes integer NOT NULL,
  file_name text,
  uploaded_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX staff_registration_documents_reg ON staff_registration_documents(registration_id, kind);

GRANT SELECT, INSERT, UPDATE, DELETE ON staff_registrations, staff_registration_documents TO bbt_app_user;
