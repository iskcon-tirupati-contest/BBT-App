-- Phase 21: monthly salary + incentive.
--   Each shift's sales are divided by a fixed divisor (default 2), whatever the number of members, and every
--   present member is credited that amount. Over a calendar month the credits add up; only the part above the
--   threshold (default ₹1,50,000) earns incentive, at the employee's percentage (default 15%).
--   Fixed salary (default ₹15,000) is per employee. Payslips are generated on the 1st for the previous month.

CREATE TABLE payroll_settings (
  id boolean PRIMARY KEY DEFAULT true CHECK (id),
  default_salary_paise bigint NOT NULL DEFAULT 1500000 CHECK (default_salary_paise BETWEEN 0 AND 100000000),
  default_incentive_bps integer NOT NULL DEFAULT 1500 CHECK (default_incentive_bps BETWEEN 0 AND 10000),
  threshold_paise bigint NOT NULL DEFAULT 15000000 CHECK (threshold_paise BETWEEN 0 AND 10000000000),
  credit_divisor integer NOT NULL DEFAULT 2 CHECK (credit_divisor BETWEEN 1 AND 20),
  updated_by uuid REFERENCES staff(id),
  updated_at timestamptz NOT NULL DEFAULT now()
);
INSERT INTO payroll_settings DEFAULT VALUES;

-- Per-employee salary (NULL = default). staff.incentive_rate_bps now means the monthly incentive percentage
-- on credit above the threshold (NULL = default 15%); old per-shift rates no longer apply, so reset them.
ALTER TABLE staff ADD COLUMN monthly_salary_paise bigint CHECK (monthly_salary_paise BETWEEN 0 AND 100000000);
UPDATE staff SET incentive_rate_bps = NULL;

CREATE TABLE payroll_runs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  month date UNIQUE NOT NULL CHECK (extract(day FROM month) = 1),
  threshold_paise bigint NOT NULL,
  credit_divisor integer NOT NULL,
  generated_at timestamptz NOT NULL DEFAULT now(),
  generated_by uuid REFERENCES staff(id) -- NULL = generated automatically on the 1st
);

CREATE TABLE payslips (
  run_id uuid NOT NULL REFERENCES payroll_runs(id) ON DELETE CASCADE,
  staff_id uuid NOT NULL REFERENCES staff(id),
  salary_paise bigint NOT NULL CHECK (salary_paise >= 0),
  credit_paise bigint NOT NULL CHECK (credit_paise >= 0),
  threshold_paise bigint NOT NULL CHECK (threshold_paise >= 0),
  rate_bps integer NOT NULL CHECK (rate_bps BETWEEN 0 AND 10000),
  excess_paise bigint NOT NULL CHECK (excess_paise >= 0),
  incentive_paise bigint NOT NULL CHECK (incentive_paise >= 0),
  total_paise bigint NOT NULL CHECK (total_paise >= 0),
  shifts_present integer NOT NULL DEFAULT 0,
  days_present integer NOT NULL DEFAULT 0,
  paid_at timestamptz,
  paid_by uuid REFERENCES staff(id),
  PRIMARY KEY (run_id, staff_id),
  CHECK ((paid_at IS NULL) = (paid_by IS NULL))
);

GRANT SELECT, INSERT, UPDATE, DELETE ON payroll_settings, payroll_runs, payslips TO bbt_app_user;

-- Shifts still snapshot an incentive rule when they open (legacy); make sure one exists so opening never fails.
INSERT INTO incentive_rules(rate_bps, effective_from, created_by)
SELECT 0, DATE '2000-01-01', id FROM staff WHERE role = 'super_admin' ORDER BY id LIMIT 1
ON CONFLICT DO NOTHING;
