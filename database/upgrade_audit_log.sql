-- Adds the full audit fields to an EXISTING utangpal database (all saved data and audit entries are kept).
-- Back it up first, run add_treasurer_audit.sql before this if you have not yet, then run this once in phpMyAdmin.
-- Do not run on a new installation: utangpal.sql already includes everything here.
USE utangpal;

-- Older entries keep these fields empty: the app did not record them at the time.
ALTER TABLE audit_log
  ADD COLUMN user_id INT NULL,
  ADD COLUMN role VARCHAR(20) NULL,
  ADD COLUMN record_ref VARCHAR(60) NOT NULL DEFAULT '',
  ADD COLUMN old_values VARCHAR(500) NOT NULL DEFAULT '',
  ADD COLUMN new_values VARCHAR(500) NOT NULL DEFAULT '',
  ADD COLUMN reason VARCHAR(255) NOT NULL DEFAULT '',
  ADD COLUMN ip_address VARCHAR(45) NOT NULL DEFAULT '',
  ADD COLUMN device VARCHAR(100) NOT NULL DEFAULT '',
  ADD COLUMN result ENUM('SUCCESS','FAILED') NOT NULL DEFAULT 'SUCCESS';

-- Until now only failed logins were logged as failures; everything else was logged after it succeeded.
UPDATE audit_log SET result='FAILED', action='LOG IN' WHERE action='FAILED LOG IN';
