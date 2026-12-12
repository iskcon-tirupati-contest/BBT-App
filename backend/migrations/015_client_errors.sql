-- Phase 0 (testing): crashes and unexpected errors reported by the app, so problems testers don't report are still seen.
CREATE TABLE client_errors (
  id bigserial PRIMARY KEY,
  received_at timestamptz NOT NULL DEFAULT now(),
  occurred_at timestamptz,
  staff_id uuid REFERENCES staff(id),          -- NULL when the crash happened before login
  kind text NOT NULL CHECK (kind IN ('crash', 'error')),
  fingerprint text NOT NULL,                    -- groups the same bug (hash of message + top of stack)
  message text NOT NULL,
  stack text,
  screen text,
  app_version text,
  version_code integer,
  device text,
  android text,
  build text                                    -- 'prod' or 'staging'
);
CREATE INDEX client_errors_received_idx ON client_errors(received_at DESC);
CREATE INDEX client_errors_fingerprint_idx ON client_errors(fingerprint, received_at DESC);
GRANT SELECT, INSERT, DELETE ON client_errors TO bbt_app_user;
GRANT USAGE, SELECT ON SEQUENCE client_errors_id_seq TO bbt_app_user;
