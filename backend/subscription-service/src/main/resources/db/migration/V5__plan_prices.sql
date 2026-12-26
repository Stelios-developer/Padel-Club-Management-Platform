-- Prices were constants in the code. Reception now changes them from the settings page; a
-- subscription keeps the amount that was paid for it.
CREATE TABLE plans (
 code VARCHAR(30) PRIMARY KEY, name VARCHAR(80) NOT NULL,
 months INTEGER NOT NULL CHECK (months > 0), price_cents INTEGER NOT NULL CHECK (price_cents > 0)
);
INSERT INTO plans(code,name,months,price_cents) VALUES
 ('MONTHLY','Club Monthly',1,4900),('QUARTERLY','Club Quarterly',3,12900),('ANNUAL','Club Annual',12,44900);
