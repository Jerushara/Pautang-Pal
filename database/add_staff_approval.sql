-- Adds staff logins and admin approval to an EXISTING utangpal database (all saved data is kept).
-- Back it up first, run add_payment_verification.sql before this if you have not yet, then run this once in phpMyAdmin.
-- Update the app on every PC as well: an old version would treat a staff login as an officer.
-- Do not run on a new installation: utangpal.sql already includes everything here.
USE utangpal;

ALTER TABLE users MODIFY role ENUM('OFFICER','TREASURER','STAFF') NOT NULL DEFAULT 'OFFICER';

-- Loans and payments entered by staff (treasurer included). They count only after an officer (admin) approves them.
-- details keeps who and how much in words, so a request stays readable if its borrower, fund or loan is deleted.
CREATE TABLE IF NOT EXISTS approval_requests (
  id INT AUTO_INCREMENT PRIMARY KEY,
  type ENUM('LOAN','PAYMENT') NOT NULL,
  borrower_id INT NULL,
  fund_id INT NULL,
  loan_id INT NULL,
  amount DECIMAL(10,2) NOT NULL,
  due_date DATE NULL,
  purpose VARCHAR(200),
  method ENUM('CASH','GCASH') NULL,
  reference VARCHAR(100),
  details VARCHAR(500) NOT NULL,
  receipt MEDIUMBLOB NOT NULL,
  status ENUM('PENDING','APPROVED','REJECTED') NOT NULL DEFAULT 'PENDING',
  submitted_by VARCHAR(50) NOT NULL,
  submitted_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  decided_by VARCHAR(50),
  decided_at DATETIME NULL,
  reason VARCHAR(255),
  FOREIGN KEY (borrower_id) REFERENCES borrowers(id) ON DELETE SET NULL,
  FOREIGN KEY (fund_id) REFERENCES fund_sources(id) ON DELETE SET NULL,
  FOREIGN KEY (loan_id) REFERENCES loans(id) ON DELETE SET NULL
);
