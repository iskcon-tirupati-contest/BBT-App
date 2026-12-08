-- Employee joining-form profile fields (HR), 1:1 with staff. Auth stays on staff; shifts stay elsewhere.

CREATE TABLE staff_profiles (
  staff_id uuid PRIMARY KEY REFERENCES staff(id) ON DELETE CASCADE,
  full_name text,
  marital_status text,
  dependents_count integer CHECK (dependents_count IS NULL OR dependents_count >= 0),
  present_address text,
  date_of_birth date,
  mobile text,
  alt_mobile text,
  blood_group text,
  two_wheeler boolean,
  has_passport_photo boolean NOT NULL DEFAULT false,
  qualification text,
  year_of_passing integer CHECK (year_of_passing IS NULL OR (year_of_passing >= 1950 AND year_of_passing <= 2100)),
  university text,
  grade text,
  percentage numeric(5,2) CHECK (percentage IS NULL OR (percentage >= 0 AND percentage <= 100)),
  specialization text,
  previous_company text,
  previous_designation text,
  work_experience text,
  date_of_resign date,
  -- Up to 3 references: [{name, relation, mobile, profession, address}, ...]
  references_json jsonb NOT NULL DEFAULT '[]'::jsonb,
  doc_resume boolean NOT NULL DEFAULT false,
  doc_bank_passbook boolean NOT NULL DEFAULT false,
  doc_aadhar boolean NOT NULL DEFAULT false,
  doc_reference_aadhar boolean NOT NULL DEFAULT false,
  date_of_joining date,
  updated_at timestamptz NOT NULL DEFAULT now()
);

INSERT INTO staff_profiles(staff_id, full_name)
SELECT id, COALESCE(NULLIF(display_name, ''), username) FROM staff
ON CONFLICT DO NOTHING;

GRANT SELECT, INSERT, UPDATE, DELETE ON staff_profiles TO bbt_app_user;
