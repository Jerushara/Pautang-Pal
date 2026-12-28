-- PautangPal database. WARNING: this erases the old 'utangpal' database and recreates it.
DROP DATABASE IF EXISTS utangpal;
CREATE DATABASE utangpal CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE utangpal;

CREATE TABLE users (
  id INT AUTO_INCREMENT PRIMARY KEY,
  username VARCHAR(50) UNIQUE NOT NULL,
  password_hash CHAR(64) NOT NULL,
  full_name VARCHAR(100) NOT NULL,
  email VARCHAR(120),
  role ENUM('OFFICER','TREASURER','STAFF') NOT NULL DEFAULT 'OFFICER',
  login_failed_attempts TINYINT UNSIGNED NOT NULL DEFAULT 0,
  login_locked_until DATETIME NULL
);

CREATE TABLE user_recovery_questions (
  user_id INT PRIMARY KEY,
  question1 VARCHAR(200) NOT NULL,
  question2 VARCHAR(200) NOT NULL,
  question3 VARCHAR(200) NOT NULL,
  answer1_salt BINARY(16) NOT NULL,
  answer1_hash BINARY(32) NOT NULL,
  answer2_salt BINARY(16) NOT NULL,
  answer2_hash BINARY(32) NOT NULL,
  answer3_salt BINARY(16) NOT NULL,
  answer3_hash BINARY(32) NOT NULL,
  failed_attempts TINYINT UNSIGNED NOT NULL DEFAULT 0,
  locked_until DATETIME NULL,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE TABLE borrowers (
  id INT AUTO_INCREMENT PRIMARY KEY,
  student_no VARCHAR(30),
  full_name VARCHAR(100) NOT NULL,
  course_year VARCHAR(50),
  email VARCHAR(120),
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Where the lending budget came from (membership fees, event revenue, ...)
CREATE TABLE fund_sources (
  id INT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(100) NOT NULL,
  description VARCHAR(200),
  total_amount DECIMAL(12,2) NOT NULL DEFAULT 0,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Event expenses use the pooled available balance; allocations show how each source was debited.
CREATE TABLE fund_expenses (
  id INT AUTO_INCREMENT PRIMARY KEY,
  fund_id INT NULL,
  event_name VARCHAR(150) NOT NULL,
  description VARCHAR(255),
  amount DECIMAL(12,2) NOT NULL,
  expense_date DATE NOT NULL,
  recorded_by VARCHAR(50),
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_fund_expenses_fund_date (fund_id, expense_date),
  CONSTRAINT fk_fund_expenses_legacy_source FOREIGN KEY (fund_id) REFERENCES fund_sources(id)
);

CREATE TABLE fund_expense_allocations (
  expense_id INT NOT NULL,
  fund_id INT NOT NULL,
  amount DECIMAL(12,2) NOT NULL,
  PRIMARY KEY (expense_id, fund_id),
  INDEX idx_fund_expense_allocations_fund (fund_id),
  FOREIGN KEY (expense_id) REFERENCES fund_expenses(id) ON DELETE CASCADE,
  FOREIGN KEY (fund_id) REFERENCES fund_sources(id)
);

CREATE TABLE loans (
  id INT AUTO_INCREMENT PRIMARY KEY,
  borrower_id INT NOT NULL,
  fund_id INT NOT NULL,
  amount DECIMAL(10,2) NOT NULL,
  monthly_rate DECIMAL(5,2) NOT NULL DEFAULT 5,
  date_lent DATE NOT NULL,
  due_date DATE NOT NULL,
  next_interest_date DATE NOT NULL,
  purpose VARCHAR(200),
  created_at DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (borrower_id) REFERENCES borrowers(id) ON DELETE CASCADE,
  FOREIGN KEY (fund_id) REFERENCES fund_sources(id)
);

-- Every monthly interest that the Timer applied (full audit trail)
CREATE TABLE interest_charges (
  id INT AUTO_INCREMENT PRIMARY KEY,
  loan_id INT NOT NULL,
  amount DECIMAL(10,2) NOT NULL,
  rate DECIMAL(5,2) NOT NULL,
  balance_before DECIMAL(10,2) NOT NULL,
  applied_on DATE NOT NULL,
  created_at DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (loan_id) REFERENCES loans(id) ON DELETE CASCADE
);

CREATE TABLE payments (
  id INT AUTO_INCREMENT PRIMARY KEY,
  loan_id INT NOT NULL,
  amount DECIMAL(10,2) NOT NULL,
  method ENUM('CASH','GCASH') NOT NULL,
  reference VARCHAR(100),
  verified TINYINT(1) NOT NULL DEFAULT 0,
  recorded_by VARCHAR(50),
  paid_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (loan_id) REFERENCES loans(id) ON DELETE CASCADE
);

-- Loans and payments entered by staff (treasurer included). They count only after an officer (admin) approves them.
-- details keeps who and how much in words, so a request stays readable if its borrower, fund or loan is deleted.
CREATE TABLE approval_requests (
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

CREATE TABLE notifications (
  id INT AUTO_INCREMENT PRIMARY KEY,
  loan_id INT NOT NULL,
  type VARCHAR(20) NOT NULL,      -- DUE_REMINDER, INTEREST, MANUAL
  channel VARCHAR(10) NOT NULL,   -- EMAIL
  status VARCHAR(10) NOT NULL,    -- SENT, FAILED
  sent_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Who did what, and when. The app only ever adds rows here.
CREATE TABLE audit_log (
  id INT AUTO_INCREMENT PRIMARY KEY,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  username VARCHAR(50) NOT NULL,
  action VARCHAR(40) NOT NULL,
  details VARCHAR(500) NOT NULL DEFAULT '',
  user_id INT NULL,
  role VARCHAR(20) NULL,
  record_ref VARCHAR(60) NOT NULL DEFAULT '',
  old_values VARCHAR(500) NOT NULL DEFAULT '',
  new_values VARCHAR(500) NOT NULL DEFAULT '',
  reason VARCHAR(255) NOT NULL DEFAULT '',
  ip_address VARCHAR(45) NOT NULL DEFAULT '',
  device VARCHAR(100) NOT NULL DEFAULT '',
  result ENUM('SUCCESS','FAILED') NOT NULL DEFAULT 'SUCCESS'
);

-- Balance = principal + all interest charges - verified payments (pending = not yet verified). Always recalculated automatically.
CREATE VIEW v_loans AS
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

-- Default logins: admin / admin123 (officer) and treasurer / treasurer123  (usba!)
INSERT INTO users(username,password_hash,full_name,role) VALUES
  ('admin',SHA2('admin123',256),'Administrator','OFFICER'),
  ('treasurer',SHA2('treasurer123',256),'Treasurer','TREASURER');
