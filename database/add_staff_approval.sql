-- Adds staff logins, admin approval and one unified fund to an EXISTING utangpal database (all saved data is kept).
-- Back it up first, run add_payment_verification.sql before this if you have not yet, then run this once in phpMyAdmin.
-- If you ran an earlier version of this file, run it again: that is safe.
-- Update the app on every PC as well: an old version would treat a staff login as an officer.
-- Do not run on a new installation: utangpal.sql already includes everything here.
USE utangpal;

ALTER TABLE users MODIFY role ENUM('OFFICER','TREASURER','STAFF') NOT NULL DEFAULT 'OFFICER';

-- Loans and payments entered by staff (treasurer included). They count only after an officer (admin) approves them.
-- details keeps who and how much in words, so a request stays readable if its borrower or loan is deleted.
CREATE TABLE IF NOT EXISTS approval_requests (
  id INT AUTO_INCREMENT PRIMARY KEY,
  type ENUM('LOAN','PAYMENT') NOT NULL,
  borrower_id INT NULL,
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
  FOREIGN KEY (loan_id) REFERENCES loans(id) ON DELETE SET NULL
);

-- Loans no longer belong to one fund source: they come from the total of all sources. Older loans keep their old source on record.
ALTER TABLE loans MODIFY fund_id INT NULL;
CREATE OR REPLACE VIEW v_loans AS
SELECT l.id, l.borrower_id, b.full_name, b.email,
  l.amount AS principal, l.monthly_rate, l.date_lent, l.due_date, l.next_interest_date, l.purpose,
  IFNULL(i.interest,0) AS interest,
  l.amount+IFNULL(i.interest,0) AS total,
  IFNULL(p.paid,0) AS paid,
  l.amount+IFNULL(i.interest,0)-IFNULL(p.paid,0) AS balance,
  IFNULL(p.pending,0) AS pending,
  CASE WHEN l.amount+IFNULL(i.interest,0)-IFNULL(p.paid,0)<=0 THEN 'PAID'
       WHEN l.due_date<CURDATE() THEN 'OVERDUE' ELSE 'ACTIVE' END AS status
FROM loans l
JOIN borrowers b ON b.id=l.borrower_id
LEFT JOIN (SELECT loan_id, SUM(amount) interest FROM interest_charges GROUP BY loan_id) i ON i.loan_id=l.id
LEFT JOIN (SELECT loan_id, SUM(IF(verified,amount,0)) paid, SUM(IF(verified,0,amount)) pending FROM payments GROUP BY loan_id) p ON p.loan_id=l.id;
