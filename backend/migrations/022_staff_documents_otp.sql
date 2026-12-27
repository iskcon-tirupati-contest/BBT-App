-- Staff documents kept on our server, a verify-and-lock switch per person, and one-time login codes.

-- Set = an admin checked this person's details and papers. While set, the person cannot change the sensitive ones.
ALTER TABLE staff_profiles
  ADD COLUMN verified_at timestamptz,
  ADD COLUMN verified_by uuid REFERENCES staff(id) ON DELETE SET NULL;

-- The file itself is on disk (DOC_DIR/<id>), never in the database.
CREATE TABLE staff_documents (
  id uuid PRIMARY KEY,
  staff_id uuid NOT NULL REFERENCES staff(id) ON DELETE CASCADE,
  kind text NOT NULL CHECK (kind IN ('photo','aadhaar','bank_passbook','resume','certificate','experience','reference_aadhaar','other')),
  mime text NOT NULL CHECK (mime IN ('image/jpeg','image/png','application/pdf')),
  size_bytes integer NOT NULL CHECK (size_bytes > 0),
  file_name text,
  uploaded_by uuid REFERENCES staff(id) ON DELETE SET NULL,
  uploaded_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX staff_documents_staff ON staff_documents(staff_id, kind);

-- One row per code sent. Only a hash is kept; rows older than a day are deleted.
CREATE TABLE login_codes (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  mobile text NOT NULL,
  staff_id uuid REFERENCES staff(id) ON DELETE CASCADE,
  code_hash text NOT NULL,
  attempts integer NOT NULL DEFAULT 0,
  used_at timestamptz,
  expires_at timestamptz NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX login_codes_mobile ON login_codes(mobile, created_at DESC);

GRANT SELECT, INSERT, UPDATE, DELETE ON staff_documents, login_codes TO bbt_app_user;
