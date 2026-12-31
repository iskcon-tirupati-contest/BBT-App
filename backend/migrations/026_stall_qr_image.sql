-- The stall's own UPI QR as a picture, shown on the seller's phone for an Offline payment. One picture per stall.
-- Replaced pictures stay here, with who put them up and when: money goes wherever this picture points.
CREATE TABLE stall_qr_images (
  id uuid PRIMARY KEY,
  qr_code_id uuid NOT NULL REFERENCES payment_qr_codes(id) ON DELETE CASCADE,
  image bytea NOT NULL,
  created_by uuid NOT NULL REFERENCES staff(id),
  created_at timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE payment_qr_codes ADD COLUMN image_id uuid REFERENCES stall_qr_images(id) ON DELETE SET NULL;
