-- The default retains the existing exact allocation policy for all payments.
-- Only an explicit sandbox simulation may enable whole-won fee rounding.
ALTER TABLE settlement_balances ADD COLUMN simulation_rounding BIT NOT NULL DEFAULT b'0';
