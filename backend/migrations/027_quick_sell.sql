-- Quick Sell: each stall's own order of best sellers on the seller's phone.
-- Copies sold before the app was used at a stall (from the old accounts). They count less every day the stall sells in the app.
CREATE TABLE stall_sales_history (
  location_id uuid NOT NULL REFERENCES locations(id) ON DELETE CASCADE,
  book_id uuid NOT NULL REFERENCES books(id) ON DELETE CASCADE,
  quantity integer NOT NULL CHECK (quantity > 0),
  days integer NOT NULL CHECK (days > 0),
  PRIMARY KEY (location_id, book_id)
);
-- Titles the admin keeps at the top of a stall's Sell screen (festival, new arrival).
CREATE TABLE stall_pins (
  location_id uuid NOT NULL REFERENCES locations(id) ON DELETE CASCADE,
  book_id uuid NOT NULL REFERENCES books(id) ON DELETE CASCADE,
  created_by uuid NOT NULL REFERENCES staff(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (location_id, book_id)
);
GRANT SELECT, INSERT, UPDATE, DELETE ON stall_sales_history, stall_pins TO bbt_app_user;
