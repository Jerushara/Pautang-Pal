-- Unverified payments stop lowering loan balances in an EXISTING utangpal database (all saved data is kept).
-- Back it up first, run add_treasurer_audit.sql and upgrade_audit_log.sql before this if you have not yet, then run this once in phpMyAdmin.
-- Do not run on a new installation: utangpal.sql already includes everything here.
USE utangpal;

-- Unverified payments saved before this update already lowered their balances. They are marked verified so that no balance
-- changes and no back interest is charged. The audit log lists each one, to check them later.
-- v_loans.pending exists only after this update, so running this again does not verify newer payments.
SET @first_run = NOT EXISTS (SELECT 1 FROM information_schema.columns
  WHERE table_schema='utangpal' AND table_name='v_loans' AND column_name='pending');
INSERT INTO audit_log(username,role,action,record_ref,details,old_values,new_values)
  SELECT 'SYSTEM','SYSTEM','DATABASE UPDATE',CONCAT('Payment #',p.id),
    CONCAT('PHP ',FORMAT(p.amount,2),' for loan #',p.loan_id,' of ',b.full_name,': saved as unverified, but already counted before this update'),
    'Verified: No','Verified: Yes'
  FROM payments p JOIN loans l ON l.id=p.loan_id JOIN borrowers b ON b.id=l.borrower_id
  WHERE p.verified=0 AND @first_run;
UPDATE payments SET verified=1, paid_at=paid_at WHERE verified=0 AND @first_run;

CREATE OR REPLACE VIEW v_loans AS
SELECT l.id, l.borrower_id, b.full_name, b.email, l.fund_id, f.name AS fund_name,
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
JOIN fund_sources f ON f.id=l.fund_id
LEFT JOIN (SELECT loan_id, SUM(amount) interest FROM interest_charges GROUP BY loan_id) i ON i.loan_id=l.id
LEFT JOIN (SELECT loan_id, SUM(IF(verified,amount,0)) paid, SUM(IF(verified,0,amount)) pending FROM payments GROUP BY loan_id) p ON p.loan_id=l.id;
