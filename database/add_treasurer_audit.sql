-- Upgrades an EXISTING utangpal database (keeps all saved data). Back it up first, then run this once in phpMyAdmin.
-- Do not run on a new installation: utangpal.sql already includes everything here.
USE utangpal;

CREATE TABLE audit_log (
  id INT AUTO_INCREMENT PRIMARY KEY,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  username VARCHAR(50) NOT NULL,
  action VARCHAR(40) NOT NULL,
  details VARCHAR(500) NOT NULL DEFAULT ''
);

-- Old rows stay NULL: only their date is known, so no time is invented for them.
ALTER TABLE loans ADD COLUMN created_at DATETIME NULL;
ALTER TABLE loans MODIFY created_at DATETIME NULL DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE interest_charges ADD COLUMN created_at DATETIME NULL;
ALTER TABLE interest_charges MODIFY created_at DATETIME NULL DEFAULT CURRENT_TIMESTAMP;

-- Existing accounts stay officers. Added last: the app checks this column to know the upgrade is complete.
-- Default treasurer login: treasurer / treasurer123  (usba!)
INSERT IGNORE INTO users(username,password_hash,full_name) VALUES ('treasurer',SHA2('treasurer123',256),'Treasurer');
ALTER TABLE users ADD COLUMN role ENUM('OFFICER','TREASURER') NOT NULL DEFAULT 'OFFICER';
UPDATE users SET role='TREASURER' WHERE username='treasurer';
