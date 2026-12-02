CREATE TABLE locations (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(), name text NOT NULL, kind text NOT NULL CHECK(kind IN ('godown','stall')), active boolean NOT NULL DEFAULT true
);
CREATE TABLE books (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(), sku text UNIQUE NOT NULL, isbn text, title text NOT NULL, language text NOT NULL, price_paise integer NOT NULL CHECK(price_paise>=0), active boolean NOT NULL DEFAULT true
);
CREATE INDEX books_isbn_idx ON books(isbn);
CREATE TABLE staff (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(), username text UNIQUE NOT NULL, password_hash text NOT NULL, role text NOT NULL CHECK(role IN ('super_admin','godown_manager','stall_manager','seller','auditor')), active boolean NOT NULL DEFAULT true
);
CREATE TABLE staff_locations (
 staff_id uuid REFERENCES staff(id), location_id uuid REFERENCES locations(id), PRIMARY KEY(staff_id,location_id)
);
CREATE TABLE stock (
 location_id uuid REFERENCES locations(id), book_id uuid REFERENCES books(id), quantity integer NOT NULL CHECK(quantity>=0), PRIMARY KEY(location_id,book_id)
);
CREATE TABLE transfers (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(), source_id uuid NOT NULL REFERENCES locations(id), destination_id uuid NOT NULL REFERENCES locations(id), created_by uuid NOT NULL REFERENCES staff(id), created_at timestamptz NOT NULL DEFAULT now(), CHECK(source_id<>destination_id)
);
CREATE TABLE transfer_lines (
 transfer_id uuid REFERENCES transfers(id), book_id uuid REFERENCES books(id), dispatched integer NOT NULL CHECK(dispatched>0), received integer NOT NULL DEFAULT 0 CHECK(received>=0 AND received<=dispatched), PRIMARY KEY(transfer_id,book_id)
);
CREATE TABLE sales (
 id uuid PRIMARY KEY, location_id uuid NOT NULL REFERENCES locations(id), seller_id uuid NOT NULL REFERENCES staff(id), payment_method text NOT NULL CHECK(payment_method IN ('cash','upi')), created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE sale_lines (
 sale_id uuid REFERENCES sales(id), book_id uuid REFERENCES books(id), quantity integer NOT NULL CHECK(quantity>0), price_paise integer NOT NULL CHECK(price_paise>=0), title_snapshot text NOT NULL, PRIMARY KEY(sale_id,book_id)
);
CREATE TABLE inventory_movements (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, location_id uuid NOT NULL REFERENCES locations(id), book_id uuid NOT NULL REFERENCES books(id), delta integer NOT NULL CHECK(delta<>0), kind text NOT NULL CHECK(kind IN ('receipt','dispatch','transfer_receipt','sale','return','adjustment')), reference_id uuid NOT NULL, actor_id uuid NOT NULL REFERENCES staff(id), created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX movements_location_book_idx ON inventory_movements(location_id,book_id,created_at);
CREATE TABLE operation_requests (
 id uuid PRIMARY KEY, actor_id uuid NOT NULL REFERENCES staff(id), operation text NOT NULL, payload_hash text NOT NULL, response jsonb NOT NULL, created_at timestamptz NOT NULL DEFAULT now()
);
