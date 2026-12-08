-- Phase 18: Razorpay Payment Link EMI (bank/card EMI; sale settles when the link is paid).

ALTER TABLE razorpay_orders
  ADD COLUMN IF NOT EXISTS channel text NOT NULL DEFAULT 'upi_qr'
    CHECK (channel IN ('upi_qr', 'emi_link'));
ALTER TABLE razorpay_orders ADD COLUMN IF NOT EXISTS payment_link_id text UNIQUE;
ALTER TABLE razorpay_orders ADD COLUMN IF NOT EXISTS payment_link_url text;

DO $$ DECLARE n text; BEGIN
  FOR n IN SELECT conname FROM pg_constraint WHERE conrelid='sales'::regclass AND contype='c' AND pg_get_constraintdef(oid) LIKE '%payment_method%' LOOP
    EXECUTE format('ALTER TABLE sales DROP CONSTRAINT %I', n);
  END LOOP;
END $$;
ALTER TABLE sales ADD CONSTRAINT sales_payment_method_check CHECK (payment_method IN ('cash','upi','mixed','emi'));

DO $$ DECLARE n text; BEGIN
  FOR n IN SELECT conname FROM pg_constraint WHERE conrelid='sale_payments'::regclass AND contype='c' AND pg_get_constraintdef(oid) LIKE '%method%' LOOP
    EXECUTE format('ALTER TABLE sale_payments DROP CONSTRAINT %I', n);
  END LOOP;
END $$;
ALTER TABLE sale_payments ADD CONSTRAINT sale_payments_method_check CHECK (method IN ('cash','upi','emi'));
ALTER TABLE sale_payments ADD CONSTRAINT sale_payments_method_source CHECK (
  (method='cash' AND qr_code_id IS NULL AND razorpay_payment_id IS NULL) OR
  (method='upi' AND ((qr_code_id IS NOT NULL) <> (razorpay_payment_id IS NOT NULL))) OR
  (method='emi' AND qr_code_id IS NULL AND razorpay_payment_id IS NOT NULL)
);
