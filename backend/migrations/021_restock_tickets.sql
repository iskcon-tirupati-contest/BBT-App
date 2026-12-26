-- Phase 30: next-day restock per stall, and tickets for books missing or damaged in a challan.

-- One pending restock per stall. It covers the stall's stock movements after from_movement_id up to upto_movement_id,
-- so "what was sold" always comes from the ledger (free offer items included, voids and returns taken off).
-- Each shift close moves upto forward; packing makes a normal challan and the next close starts a new restock.
CREATE TABLE restocks (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  location_id uuid NOT NULL REFERENCES locations(id),
  business_date date NOT NULL,
  status text NOT NULL DEFAULT 'pending' CHECK (status IN ('pending','packed','skipped')),
  from_movement_id bigint NOT NULL,
  upto_movement_id bigint NOT NULL,
  transfer_id uuid REFERENCES transfers(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  finished_by uuid REFERENCES staff(id),
  finished_at timestamptz,
  CHECK ((status = 'pending') = (finished_at IS NULL)),
  CHECK ((status = 'packed') = (transfer_id IS NOT NULL))
);
CREATE UNIQUE INDEX restocks_one_pending_idx ON restocks(location_id) WHERE status = 'pending';
CREATE INDEX movements_location_id_idx ON inventory_movements(location_id, id);

-- What the receiver reported when checking a challan.
ALTER TABLE transfer_lines
  ADD COLUMN missing integer NOT NULL DEFAULT 0 CHECK (missing >= 0),
  ADD COLUMN damaged integer NOT NULL DEFAULT 0 CHECK (damaged >= 0);

CREATE TABLE stock_tickets (
  id uuid PRIMARY KEY,
  transfer_id uuid NOT NULL UNIQUE REFERENCES transfers(id),
  location_id uuid NOT NULL REFERENCES locations(id),
  note text,
  raised_by uuid NOT NULL REFERENCES staff(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  status text NOT NULL DEFAULT 'open' CHECK (status IN ('open','resolved')),
  -- Where the missing books turned out to be: still in the godown, at the stall after all, or lost.
  resolution text CHECK (resolution IN ('godown','stall','lost')),
  resolve_note text,
  resolved_by uuid REFERENCES staff(id),
  resolved_at timestamptz,
  CHECK ((status = 'resolved') = (resolution IS NOT NULL))
);

GRANT SELECT, INSERT, UPDATE ON restocks, stock_tickets TO bbt_app_user;
